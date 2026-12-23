package at.hl7.testing.runner.workbench.explore;

import at.hl7.testing.runner.core.model.FhirVersion;
import at.hl7.testing.runner.core.spi.ValidationResult;
import at.hl7.testing.runner.testsupport.InMemoryFhirServer;
import at.hl7.testing.runner.testsupport.InMemoryFhirServer.Answer;
import at.hl7.testing.runner.workbench.Samples;
import at.hl7.testing.runner.workbench.WorkbenchFixture;
import at.hl7.testing.runner.workbench.common.WorkbenchException;
import at.hl7.testing.runner.workbench.validate.StubBackends;
import at.hl7.testing.runner.workbench.validate.ValidationView;
import at.hl7.testing.runner.workbench.workspace.IgEntry;
import at.hl7.testing.runner.workbench.workspace.IgSource;
import at.hl7.testing.runner.workbench.workspace.ServerProfile;
import at.hl7.testing.runner.workbench.workspace.Suite;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** What the explorer says about the body of an exchange is what a validator says, asked as a run asks it (ADR-0035). */
class ExchangeValidatorTest {

    @TempDir
    Path workspace;
    @TempDir
    Path cache;
    StubBackends backends = new StubBackends().withManaged();
    WorkbenchFixture fixture;
    InMemoryFhirServer server;
    ExchangeValidator validator;

    @BeforeEach
    void start() {
        fixture = new WorkbenchFixture(workspace, cache, backends, List.of(), null);
        server = InMemoryFhirServer.start("4.0.1");
        server.on("GET", "/Patient/pat-1", Answer.json(200, Samples.PATIENT));
        fixture.workbench.servers().create(new ServerProfile("local", "Local", server.baseUrl(), Map.of(), null, "R4",
                null, null));
        fixture.workbench.igs().create(new IgEntry("example", "Example", IgSource.ofPackage("example.ig#1.0.0"), null, null));
        fixture.workbench.suites().create(new Suite("with-ig", "with-ig", "R4", List.of("example"), null, null));
        validator = fixture.workbench.exchangeValidator();
    }

    @AfterEach
    void stop() {
        server.close();
        fixture.close();
    }

    String send(String method, String path, String body) {
        return fixture.workbench.explorer().send(new ExploreRequest("local", method, path, null, body, null)).id();
    }

    static ValidateExchange response(String suite, String profile) {
        return new ValidateExchange(null, suite, profile, null, null);
    }

    @Test
    void theResponseIsValidatedAsTheVersionOfTheServerWithTheSuitesIgsAndProfile() {
        String id = send("GET", "Patient/pat-1", null);

        ValidationView view = validator.validate(id, response("with-ig", WorkbenchFixture.EXAMPLE_PATIENT));

        assertThat(view.state()).isEqualTo("valid");
        assertThat(view.version()).isEqualTo("R4");
        assertThat(backends.requests).singleElement().satisfies(request -> {
            assertThat(request.resource().text()).contains("\"resourceType\"").contains("Patient");
            assertThat(request.fhirVersion()).isEqualTo(FhirVersion.R4);
            assertThat(request.profile()).isEqualTo(WorkbenchFixture.EXAMPLE_PATIENT);
            assertThat(request.igs()).containsExactly("example.ig#1.0.0");
        });
    }

    @Test
    void whatTheValidatorFindsIsShownWithItsPlace() {
        backends.managed = request -> new ValidationResult(List.of(new ValidationResult.Issue(
                ValidationResult.Severity.ERROR, "Patient.name", "A name needs a family", 4, 12)));
        String id = send("GET", "Patient/pat-1", null);

        ValidationView view = validator.validate(id, response(null, null));

        assertThat(view.state()).isEqualTo("invalid");
        assertThat(view.issues()).singleElement().satisfies(issue -> {
            assertThat(issue.message()).isEqualTo("A name needs a family");
            assertThat(issue.line()).isEqualTo(4);
        });
    }

    @Test
    void theBodyOfTheRequestCanBeValidatedInstead() {
        server.on("POST", "/Patient", Answer.json(201, Samples.PATIENT));
        String id = send("POST", "Patient", Samples.PATIENT);

        ValidationView view = validator.validate(id, new ValidateExchange("request", null, null, null, null));

        assertThat(view.state()).isEqualTo("valid");
        assertThat(backends.requests).hasSize(1);
    }

    @Test
    void aRequestWithoutABodyHasNothingToValidateAndNothingIsSent() {
        String id = send("GET", "Patient/pat-1", null);

        assertThatThrownBy(() -> validator.validate(id, new ValidateExchange("request", null, null, null, null)))
                .isInstanceOf(WorkbenchException.class).hasMessageContaining("no request body");
        assertThat(backends.requests).isEmpty();
    }

    @Test
    void aTargetThatIsNeitherRequestNorResponseIsRefused() {
        String id = send("GET", "Patient/pat-1", null);

        assertThatThrownBy(() -> validator.validate(id, new ValidateExchange("headers", null, null, null, null)))
                .isInstanceOf(WorkbenchException.class).hasMessageContaining("'response' or 'request'");
    }

    @Test
    void anExchangeThatIsNotOfThisSessionIsNotFound() {
        assertThatThrownBy(() -> validator.validate("REQ-9999", response(null, null)))
                .isInstanceOf(WorkbenchException.class).extracting(e -> ((WorkbenchException) e).kind())
                .isEqualTo(WorkbenchException.Kind.NOT_FOUND);
    }

    @Test
    void aProfileNoIgOfTheSuiteDefinesIsNotValidatedWithTheReason() {
        String id = send("GET", "Patient/pat-1", null);

        ValidationView view = validator.validate(id, response("with-ig", "http://example.org/fhir/StructureDefinition/unknown"));

        assertThat(view.state()).isEqualTo("not-validated");
        assertThat(view.reason()).contains("defines the profile");
        assertThat(backends.requests).isEmpty();
    }

    @Test
    void withoutAnyValidatorTheAnswerIsNotValidatedAndNeverValid() {
        backends.managedConfigured = false;
        String id = send("GET", "Patient/pat-1", null);

        ValidationView view = validator.validate(id, response(null, null));

        assertThat(view.state()).isEqualTo("not-validated");
        assertThat(view.reason()).isNotBlank();
    }
}
