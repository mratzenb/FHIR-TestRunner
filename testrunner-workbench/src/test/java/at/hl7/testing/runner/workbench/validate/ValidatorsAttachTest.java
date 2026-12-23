package at.hl7.testing.runner.workbench.validate;

import at.hl7.testing.runner.core.config.ValidationConfig;
import at.hl7.testing.runner.core.model.FhirVersion;
import at.hl7.testing.runner.testsupport.FakeValidatorJar;
import at.hl7.testing.runner.testsupport.FakeValidatorServer;
import at.hl7.testing.runner.workbench.Samples;
import at.hl7.testing.runner.workbench.WorkbenchFixture;
import at.hl7.testing.runner.workbench.workspace.IgEntry;
import at.hl7.testing.runner.workbench.workspace.IgSource;
import at.hl7.testing.runner.workbench.workspace.Suite;
import at.hl7.testing.runner.workbench.workspace.ValidatorProfile;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The real adapters behind the router (ADR-0035): a validator server that is <em>already running</em> – here the fake of the test
 * support, a process of its own – is attached and used, never started or stopped, and only for what it declares.
 */
class ValidatorsAttachTest {

    @TempDir
    Path workspace;
    @TempDir
    Path cache;
    @TempDir
    Path serverFolder;
    FakeValidatorServer server;
    WorkbenchFixture fixture;
    Validators validators;

    @BeforeEach
    void start() {
        server = FakeValidatorServer.start(serverFolder, "-version", "4.0", "-ig", "example.ig#1.0.0");
        fixture = new WorkbenchFixture(workspace, cache, ValidatorBackends.of(ValidationConfig.defaults()), List.of(), null);
        validators = fixture.workbench.validators();
        fixture.workbench.igs().create(new IgEntry("example", "Example", IgSource.ofPackage("example.ig#1.0.0"), null, null));
        fixture.workbench.suites().create(new Suite("with-ig", "with-ig", "R4", List.of("example"), null, null));
        fixture.workbench.suites().create(new Suite("plain", "plain", "R4", List.of(), null, null));
        validators.create(new ValidatorProfile("local", "Local validator", "attach", "R4", server.url().toString(),
                List.of("example.ig#1.0.0"), false, null));
    }

    @AfterEach
    void stop() {
        fixture.close();
        server.close();
    }

    @Test
    void aTestScriptIsValidatedByTheRunningServerAndInvalidWhenItSaysSo() {
        ValidationView valid = validators.validate(new ValidationInput(Samples.containedTestScript("c"), FhirVersion.R4, null,
                null, null));
        ValidationView invalid = validators.validate(new ValidationInput(Samples.containedTestScript("c")
                .replace("\"status\":\"draft\"", "\"status\":\"" + FakeValidatorJar.INVALID_MARKER + "\""), FhirVersion.R4,
                null, null, null));

        assertThat(valid.state()).isEqualTo("valid");
        assertThat(valid.validator()).isEqualTo("local");
        assertThat(invalid.state()).isEqualTo("invalid");
        assertThat(invalid.issues()).hasSize(1).first().satisfies(i -> assertThat(i.message()).contains("fake error 1"));
        assertThat(server.isRunning()).as("it is not the workbench's to stop").isTrue();
        assertThat(server.validations()).hasSize(2);
    }

    @Test
    void theSuitesIgsAreDeclaredByTheValidatorSoItIsUsedForThatSuite() {
        ValidationView view = validators.validate(new ValidationInput(Samples.PATIENT, FhirVersion.R4,
                WorkbenchFixture.EXAMPLE_PATIENT, "with-ig", null));

        assertThat(view.state()).isEqualTo("valid");
        assertThat(view.validator()).isEqualTo("local");
        assertThat(view.igs()).containsExactly("example.ig#1.0.0");
        assertThat(server.validations()).singleElement().asString().contains(WorkbenchFixture.EXAMPLE_PATIENT);
    }

    @Test
    void aValidatorThatDoesNotDeclareAnIgOfTheSuiteIsNeverUsedForIt() {
        validators.delete("local");
        validators.create(new ValidatorProfile("local", "Local validator", "attach", "R4", server.url().toString(),
                List.of(), false, null));

        ValidationView view = validators.validate(new ValidationInput(Samples.PATIENT, FhirVersion.R4, null, "with-ig", null));

        assertThat(view.state()).isEqualTo("not-validated");
        assertThat(view.reason()).contains("does not declare the IG example.ig#1.0.0")
                .contains("rather than validating against fewer definitions");
        assertThat(server.validations()).isEmpty();
    }

    @Test
    void forAnotherFhirVersionThereIsNoValidatorAndNothingIsSent() {
        ValidationView view = validators.validate(new ValidationInput(Samples.PATIENT, FhirVersion.R5, null, "plain", null));

        assertThat(view.state()).isEqualTo("not-validated");
        assertThat(view.reason()).contains("There is no validator for FHIR R5");
        assertThat(server.validations()).isEmpty();
    }

    @Test
    void aValidatorThatIsNotThereAnymoreIsNotValidatedNotAFailure() {
        server.close();

        ValidationView view = validators.validate(new ValidationInput(Samples.PATIENT, FhirVersion.R4, null, "plain", null));

        assertThat(view.state()).isEqualTo("not-validated");
        assertThat(view.reason()).contains("Local validator").containsAnyOf("cannot be reached", "failed");
    }

    @Test
    void theNegativeControlCatchesAValidatorThatNeverSaysInvalid() {
        // the fake says "invalid" only for its marker, so a TestScript without the required elements is accepted
        ValidatorCheck check = validators.check("local");

        assertThat(check.ready()).isFalse();
        assertThat(check.problems()).singleElement().asString().contains("this validator validates nothing, do not trust it");
        assertThat(check.versions().getFirst().valid().state()).isEqualTo("valid");
        assertThat(check.versions().getFirst().invalid().state()).isEqualTo("valid");
    }
}
