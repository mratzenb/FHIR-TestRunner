package at.hl7.testing.runner.core.engine;

import at.hl7.testing.runner.core.engine.AssertionPreview.Subject;
import at.hl7.testing.runner.core.engine.AssertionPreview.Verdict;
import at.hl7.testing.runner.core.http.Exchange;
import at.hl7.testing.runner.core.http.FhirRequest;
import at.hl7.testing.runner.core.http.FhirResponse;
import at.hl7.testing.runner.core.http.HttpHeaders;
import at.hl7.testing.runner.core.model.Assertion;
import at.hl7.testing.runner.core.model.Body;
import at.hl7.testing.runner.core.model.Check;
import at.hl7.testing.runner.core.model.FhirVersion;
import at.hl7.testing.runner.core.model.HttpMethod;
import at.hl7.testing.runner.core.model.Operator;
import at.hl7.testing.runner.core.model.ProfileDeclaration;
import at.hl7.testing.runner.core.report.Outcome;
import at.hl7.testing.runner.core.spi.ProfileValidator;
import at.hl7.testing.runner.core.spi.ValidationRequest;
import at.hl7.testing.runner.core.spi.ValidationResult;
import at.hl7.testing.runner.core.spi.ValidatorUnavailableException;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The preview of an assertion on an exchange says what the run would decide: pass, fail with the engine's message, or
 * error. The tests pin that it is the engine's decision – the messages of {@code AssertionsTest} and the rules of
 * {@code warningOnly} – and not a second implementation.
 */
class AssertionPreviewTest {

    static final String PATIENT = """
            {"resourceType":"Patient","id":"pat-1","birthDate":"2026-01","name":[{"family":"Bucher"},{"family":"Mayer"}]}""";

    final AssertionPreview preview = AssertionPreview.of(FhirVersion.R4, new StubFhirPath());

    static Exchange exchange(int status, String body) {
        HttpHeaders headers = HttpHeaders.of(Map.of("Content-Type", List.of("application/fhir+json;charset=UTF-8")));
        FhirRequest request = new FhirRequest(HttpMethod.GET, URI.create("http://localhost/fhir/Patient/pat-1"),
                HttpHeaders.of(Map.of("Accept", List.of("application/fhir+json"))), null);
        return new Exchange("REQ-0001", request, FhirResponse.text(status, "OK", "HTTP/1.1", headers, body),
                Duration.ofMillis(12));
    }

    static Assertion assertion(Check check, Operator operator, String value) {
        return Assertion.builder(check).operator(operator).value(value).build();
    }

    Verdict preview(Assertion assertion) {
        return preview.preview(assertion, Subject.of(exchange(200, PATIENT)));
    }

    @Test
    void anAssertionThatHoldsPasses() {
        Verdict verdict = preview(assertion(new Check.Expression("Patient.id"), Operator.EQUALS, "pat-1"));

        assertThat(verdict.outcome()).isEqualTo(Outcome.PASS);
        assertThat(verdict.outcome()).isEqualTo(Outcome.PASS);
        assertThat(verdict.message()).isNull();
        assertThat(verdict.warning()).isFalse();
        assertThat(verdict.requestId()).isEqualTo("REQ-0001");
        assertThat(verdict.description()).isEqualTo("expression 'Patient.id' equals 'pat-1'");
    }

    @Test
    void anAssertionThatDoesNotHoldFailsWithTheMessageOfTheEngine() {
        Verdict verdict = preview(assertion(new Check.ResponseCode("201"), Operator.EQUALS, null));

        assertThat(verdict.outcome()).isEqualTo(Outcome.FAIL);
        assertThat(verdict.outcome()).isNotEqualTo(Outcome.PASS);
        assertThat(verdict.message()).isEqualTo("Expected '201', got '200'");
        assertThat(verdict.requestId()).isEqualTo("REQ-0001");
    }

    @Test
    void severalValuesWhereOneIsExpectedFailListingThem() {
        Verdict verdict = preview(assertion(new Check.Expression("Patient.name[*].family"), Operator.EQUALS, "Bucher"));

        assertThat(verdict.outcome()).isEqualTo(Outcome.FAIL);
        assertThat(verdict.message()).contains("returned 2 values where one was expected", "Bucher", "Mayer");
    }

    @Test
    void datesOfDifferentPrecisionFailBecauseTheyCannotBeCompared() {
        Verdict verdict = preview(assertion(new Check.Expression("Patient.birthDate"), Operator.GREATER_THAN,
                "2026-01-15"));

        assertThat(verdict.outcome()).isEqualTo(Outcome.FAIL);
        assertThat(verdict.message()).contains("cannot be compared");
    }

    @Test
    void whatCannotBeEvaluatedIsAnError() {
        Verdict verdict = preview(assertion(new Check.RequestMethod("get"), Operator.EQUALS, "get"));

        assertThat(verdict.outcome()).isEqualTo(Outcome.ERROR);
        assertThat(verdict.message()).contains("requestMethod is not supported");
    }

    @Test
    void theRulesOfTheLoadPhaseApplyFirst() {
        Verdict verdict = preview(assertion(new Check.ContentType("json"), Operator.GREATER_THAN, "x"));

        assertThat(verdict.outcome()).isEqualTo(Outcome.ERROR);
        assertThat(verdict.message()).contains("Operator greaterThan cannot be used with contentType");
    }

    @Test
    void anOperatorThatNeedsAValueNeedsOneInThePreviewToo() {
        Verdict verdict = preview(assertion(new Check.Expression("Patient.id"), Operator.EQUALS, null));

        assertThat(verdict.outcome()).isEqualTo(Outcome.ERROR);
        assertThat(verdict.message()).isEqualTo("Operator equals needs a value or compareToSourceId");
    }

    @Test
    void aFailureOfAWarningOnlyAssertionPassesWithTheWarning() {
        Assertion assertion = assertion(new Check.ResponseCode("201"), Operator.EQUALS, null).toBuilder()
                .warningOnly(true).build();

        Verdict verdict = preview(assertion);

        assertThat(verdict.outcome()).as("as in a run").isEqualTo(Outcome.PASS);
        assertThat(verdict.warning()).isTrue();
        assertThat(verdict.message()).isEqualTo("Expected '201', got '200'");
    }

    @Test
    void aVariableIsAnErrorBecauseItsValueComesFromARun() {
        Verdict verdict = preview(assertion(new Check.Expression("Patient.id"), Operator.EQUALS, "${patientId}"));

        assertThat(verdict.outcome()).isEqualTo(Outcome.ERROR);
        assertThat(verdict.message()).contains("${patientId}", "a preview cannot resolve it");
    }

    @Test
    void theRequestIsCheckedWithDirectionRequest() {
        Assertion assertion = assertion(new Check.HeaderField("Accept"), Operator.EQUALS, "application/fhir+json")
                .toBuilder().direction("request").build();

        assertThat(preview(assertion).outcome()).isEqualTo(Outcome.PASS);
    }

    @Test
    void aSourceIdNamesAFixtureOrAKeptExchange() {
        Subject subject = Subject.of(exchange(200, PATIENT))
                .withFixture("expected", Body.json("{\"resourceType\":\"Patient\",\"id\":\"pat-1\"}"))
                .withExchange("earlier", exchange(404, "{\"resourceType\":\"OperationOutcome\"}"));

        Verdict minimum = preview.preview(Assertion.builder(new Check.MinimumId("expected")).build(), subject);
        Verdict earlier = preview.preview(Assertion.builder(new Check.ResponseCode("404")).sourceId("earlier")
                .operator(Operator.EQUALS).build(), subject);
        Verdict unknown = preview.preview(Assertion.builder(new Check.ResponseCode("404")).sourceId("nobody")
                .operator(Operator.EQUALS).build(), subject);

        assertThat(minimum.outcome()).isEqualTo(Outcome.PASS);
        assertThat(earlier.outcome()).isEqualTo(Outcome.PASS);
        assertThat(unknown.outcome()).isEqualTo(Outcome.ERROR);
        assertThat(unknown.message()).contains("sourceId 'nobody' is neither a fixture nor the responseId or requestId");
    }

    @Test
    void compareToSourceIdTakesTheExpectedValueFromAnotherSource() {
        Subject subject = Subject.of(exchange(200, PATIENT))
                .withFixture("expected", Body.json("{\"resourceType\":\"Patient\",\"id\":\"pat-1\"}"));
        Assertion assertion = Assertion.builder(new Check.Expression("Patient.id")).operator(Operator.EQUALS)
                .compareToSourceId("expected").compareToSourceExpression("Patient.id").build();

        assertThat(preview.preview(assertion, subject).outcome()).isEqualTo(Outcome.PASS);
    }

    @Test
    void validatingWithoutAValidatorPassesWithAWarningAsInARunWithValidationOff() {
        AssertionPreview withProfiles = new AssertionPreview(FhirVersion.R4, new StubFhirPath(),
                ProfileValidator.DISABLED, List.of(new ProfileDeclaration("p", "http://example.org/StructureDefinition/p")),
                null, List.of());

        Verdict declared = withProfiles.preview(Assertion.builder(new Check.ValidateProfile("p")).build(),
                Subject.of(exchange(200, PATIENT)));
        Verdict undeclared = withProfiles.preview(Assertion.builder(new Check.ValidateProfile("q")).build(),
                Subject.of(exchange(200, PATIENT)));

        assertThat(declared.outcome()).isEqualTo(Outcome.PASS);
        assertThat(declared.warning()).isTrue();
        assertThat(declared.message()).isEqualTo("Profile validation is disabled, http://example.org/StructureDefinition/p"
                + " was not checked");
        assertThat(undeclared.outcome()).as("an undeclared profile is an error even then").isEqualTo(Outcome.ERROR);
        assertThat(undeclared.message()).contains("validateProfileId 'q' is not declared in TestScript.profile");
    }

    @Test
    void validatesWithTheGivenValidatorAndNeverTurnsItsFailureIntoAPass() {
        AtomicReference<ValidationRequest> asked = new AtomicReference<>();
        ProfileValidator invalid = new ProfileValidator() {
            @Override
            public boolean isEnabled() {
                return true;
            }

            @Override
            public ValidationResult validate(ValidationRequest request) {
                asked.set(request);
                return new ValidationResult(List.of(new ValidationResult.Issue(
                        ValidationResult.Severity.ERROR, "Patient.name", "name is missing")));
            }
        };
        ProfileValidator gone = new ProfileValidator() {
            @Override
            public boolean isEnabled() {
                return true;
            }

            @Override
            public ValidationResult validate(ValidationRequest request) {
                throw new ValidatorUnavailableException("The validator at http://localhost:8082 cannot be reached");
            }
        };
        List<ProfileDeclaration> profiles = List.of(new ProfileDeclaration("p", "http://example.org/StructureDefinition/p"));
        Assertion assertion = Assertion.builder(new Check.ValidateProfile("p")).build();

        Verdict failed = new AssertionPreview(FhirVersion.R4, new StubFhirPath(), invalid, profiles, null,
                List.of("example.ig#1.0.0")).preview(assertion, Subject.of(exchange(200, PATIENT)));
        Verdict unavailable = new AssertionPreview(FhirVersion.R4, new StubFhirPath(), gone, profiles, null, List.of())
                .preview(assertion, Subject.of(exchange(200, PATIENT)));

        assertThat(failed.outcome()).isEqualTo(Outcome.FAIL);
        assertThat(failed.message()).contains("Not conformant to http://example.org/StructureDefinition/p",
                "name is missing");
        assertThat(asked.get().profile()).isEqualTo("http://example.org/StructureDefinition/p");
        assertThat(asked.get().igs()).containsExactly("example.ig#1.0.0");
        assertThat(unavailable.outcome()).isEqualTo(Outcome.ERROR);
        assertThat(unavailable.message()).contains("cannot be reached");
    }
}
