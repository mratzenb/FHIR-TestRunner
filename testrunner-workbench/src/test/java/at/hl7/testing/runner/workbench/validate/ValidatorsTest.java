package at.hl7.testing.runner.workbench.validate;

import at.hl7.testing.runner.core.model.FhirVersion;
import at.hl7.testing.runner.core.spi.ValidationResult;
import at.hl7.testing.runner.workbench.Samples;
import at.hl7.testing.runner.workbench.WorkbenchFixture;
import at.hl7.testing.runner.workbench.common.WorkbenchException;
import at.hl7.testing.runner.workbench.workspace.IgEntry;
import at.hl7.testing.runner.workbench.workspace.IgSource;
import at.hl7.testing.runner.workbench.workspace.Suite;
import at.hl7.testing.runner.workbench.workspace.ValidatorProfile;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Validation in the workbench (ADR-0035): the validators, routing to the one that fits, and the three states a person sees –
 * never a pass for a validation that did not happen, never a validation against fewer definitions than the suite has.
 */
class ValidatorsTest {

    static final String TESTSCRIPT = Samples.testScript("ts-1", "Patient/pat-1", null);

    @TempDir
    Path workspace;
    @TempDir
    Path cache;
    StubBackends backends = new StubBackends();
    WorkbenchFixture fixture;
    Validators validators;

    @BeforeEach
    void start() {
        fixture = new WorkbenchFixture(workspace, cache, backends, List.of(), null);
        validators = fixture.workbench.validators();
        fixture.workbench.igs().create(new IgEntry("example", "Example", IgSource.ofPackage("example.ig#1.0.0"), null, null));
        fixture.workbench.suites().create(new Suite("plain", "plain", "AUTO", List.of(), null, null));
        fixture.workbench.suites().create(new Suite("with-ig", "with-ig", "R4", List.of("example"), null, null));
    }

    @AfterEach
    void stop() {
        fixture.close();
    }

    static ValidatorProfile attach(String id, String version, String url, String... igs) {
        return new ValidatorProfile(id, "Validator " + id, "attach", version, url, List.of(igs), false, null);
    }

    ValidationView validate(String text, FhirVersion version, String profile, String suite, String validatorId) {
        return validators.validate(new ValidationInput(text, version, profile, suite, validatorId));
    }

    // ---- the list

    @Test
    void theManagedValidatorIsListedWhenTheSettingsConfigureOneAndCannotBeChanged() {
        assertThat(validators.list()).isEmpty();
        backends.withManaged();

        assertThat(validators.list()).singleElement().satisfies(v -> {
            assertThat(v.id()).isEqualTo("managed");
            assertThat(v.builtIn()).isTrue();
            assertThat(v.fhirVersion()).as("for any version").isNull();
        });
    }

    @Test
    void anAttachedValidatorIsAddedWithAnIdMadeFromItsNameAndItsSettingsAreChecked() {
        ValidatorView created = validators.create(new ValidatorProfile("", "My validator", "attach", "r4",
                "http://localhost:8082", List.of("example.ig#1.0.0"), false, null));

        assertThat(created.id()).isEqualTo("my-validator");
        assertThat(created.fhirVersion()).isEqualTo("R4");
        assertThat(created.igs()).containsExactly("example.ig#1.0.0");
        assertThat(created.problems()).isEmpty();
        assertThatThrownBy(() -> validators.create(attach("my-validator", "R4", "http://localhost:8082")))
                .isInstanceOfSatisfying(WorkbenchException.class, e -> assertThat(e.kind())
                        .isEqualTo(WorkbenchException.Kind.CONFLICT));
    }

    @Test
    void whatCannotBeAnAttachedValidatorIsRefusedWithEveryReason() {
        assertThatThrownBy(() -> validators.create(new ValidatorProfile("v", "", "managed", null, null, null, false, null)))
                .isInstanceOfSatisfying(WorkbenchException.class, e -> assertThat(e.problems())
                        .anyMatch(p -> p.contains("The name is required"))
                        .anyMatch(p -> p.contains("Only a validator that is already running"))
                        .anyMatch(p -> p.contains("FHIR version"))
                        .anyMatch(p -> p.contains("URL of the running validator")));
        assertThatThrownBy(() -> validators.create(attach("far", "R4", "http://validator.example.org:8082")))
                .isInstanceOfSatisfying(WorkbenchException.class, e -> assertThat(e.getMessage())
                        .contains("not on this machine").contains("allow-remote"));
    }

    @Test
    void aValidatorOnAnotherMachineIsAddedOnlyByAnExplicitSetting() {
        ValidatorView remote = validators.create(new ValidatorProfile("far", "Far", "attach", "R4",
                "http://validator.example.org:8082", List.of(), true, null));

        assertThat(remote.allowRemote()).isTrue();
    }

    @Test
    void updatingKeepsTheIdAndDeletingTakesItOutOfTheListOnly() {
        validators.create(attach("v", "R4", "http://localhost:8082"));

        assertThat(validators.update("v", attach("v", "R5", "http://localhost:8083")).fhirVersion()).isEqualTo("R5");
        assertThatThrownBy(() -> validators.update("v", attach("other", "R5", "http://localhost:8083")))
                .isInstanceOf(WorkbenchException.class).hasMessageContaining("cannot change");
        validators.delete("v");
        assertThat(validators.list()).isEmpty();
        assertThatThrownBy(() -> validators.delete("v")).isInstanceOf(WorkbenchException.class);
    }

    // ---- validating

    @Test
    void aTestScriptIsValidWhenTheValidatorSaysSoAndInvalidWithTheIssuesPlacedWhereTheValidatorPlacedThem() {
        backends.withManaged();

        ValidationView valid = validate(TESTSCRIPT, FhirVersion.R4, null, null, null);
        ValidationView invalid = validate("{\"resourceType\":\"TestScript\",\"id\":\"x\"}", FhirVersion.R4, null, null, null);

        assertThat(valid.state()).isEqualTo("valid");
        assertThat(valid.validator()).isEqualTo("managed");
        assertThat(invalid.state()).isEqualTo("invalid");
        assertThat(invalid.issues()).singleElement().satisfies(issue -> {
            assertThat(issue.severity()).isEqualTo("error");
            assertThat(issue.expression()).isEqualTo("TestScript.status");
            assertThat(issue.line()).isEqualTo(3);
            assertThat(issue.col()).isEqualTo(7);
        });
    }

    @Test
    void withoutAnyValidatorNothingIsValidatedAndTheReasonSaysWhatIsMissing() {
        ValidationView view = validate(TESTSCRIPT, FhirVersion.R4, null, null, null);

        assertThat(view.state()).isEqualTo("not-validated");
        assertThat(view.isValid()).isFalse();
        assertThat(view.reason()).contains("no validator for FHIR R4", "none is attached",
                "workbench.validation.validator-jar is not set");
    }

    @Test
    void aValidatorOfAnotherVersionIsNotUsedAndNeverTurnedIntoAPass() {
        validators.create(attach("r5", "R5", "http://localhost:8082"));
        backends.attached.put("r5", StubBackends.STRICT);

        ValidationView view = validate(TESTSCRIPT, FhirVersion.R4, null, null, null);

        assertThat(view.state()).isEqualTo("not-validated");
        assertThat(view.reason()).contains("no validator for FHIR R4").contains("[R5]");
        assertThat(backends.requests).isEmpty();
    }

    @Test
    void aValidatorThatCannotBeReachedIsNotValidatedWithTheReasonNotAFailureOfTheRequest() {
        validators.create(attach("down", "R4", "http://localhost:1"));

        ValidationView view = validate(TESTSCRIPT, FhirVersion.R4, null, null, null);

        assertThat(view.state()).isEqualTo("not-validated");
        assertThat(view.reason()).contains("Validator down", "cannot be reached");
    }

    @Test
    void anAttachedValidatorIsTriedBeforeTheManagedOneAndTheManagedOneIsTheFallback() {
        backends.withManaged();
        validators.create(attach("local", "R4", "http://localhost:8082"));
        backends.attached.put("local", StubBackends.STRICT);

        assertThat(validate(TESTSCRIPT, FhirVersion.R4, null, null, null).validator()).isEqualTo("local");
        assertThat(validate(TESTSCRIPT, FhirVersion.R5, null, null, null).validator())
                .as("no attached validator for R5").isEqualTo("managed");

        backends.attached.remove("local");
        ValidationView fallback = validate(TESTSCRIPT, FhirVersion.R4, null, null, null);
        assertThat(fallback.validator()).as("the attached one cannot be reached").isEqualTo("managed");
    }

    @Test
    void aValidatorCanBeChosenByTheAuthor() {
        backends.withManaged();
        validators.create(attach("local", "R4", "http://localhost:8082"));
        backends.attached.put("local", StubBackends.STRICT);

        assertThat(validate(TESTSCRIPT, FhirVersion.R4, null, null, "managed").validator()).isEqualTo("managed");
        assertThatThrownBy(() -> validate(TESTSCRIPT, FhirVersion.R4, null, null, "nope"))
                .isInstanceOfSatisfying(WorkbenchException.class, e -> assertThat(e.kind())
                        .isEqualTo(WorkbenchException.Kind.NOT_FOUND));
    }

    // ---- the suite's IGs and profiles

    @Test
    void theRequestCarriesTheIgsOfTheSuiteAsAResolvedPackageAndItsProfilesFolderAsARunBuildsIt() {
        backends.withManaged();

        validate(Samples.PATIENT, FhirVersion.R4, WorkbenchFixture.EXAMPLE_PATIENT, "with-ig", null);

        assertThat(backends.requests).singleElement().satisfies(request -> {
            assertThat(request.profile()).isEqualTo(WorkbenchFixture.EXAMPLE_PATIENT);
            assertThat(request.igs()).containsExactly("example.ig#1.0.0");
            assertThat(request.profilesDir()).isEqualTo(fixture.workbench.workspace().root().resolve("with-ig")
                    .resolve("Profiles"));
            assertThat(request.fhirVersion()).isEqualTo(FhirVersion.R4);
        });
    }

    @Test
    void aProfileNoIgOfTheSuiteDefinesIsNotValidatedAndNothingIsSentToTheValidator() {
        backends.withManaged();

        ValidationView view = validate(Samples.PATIENT, FhirVersion.R4, "http://example.org/fhir/StructureDefinition/unknown",
                "with-ig", null);

        assertThat(view.state()).isEqualTo("not-validated");
        assertThat(view.reason()).contains("No IG of the suite 'with-ig' defines the profile").contains("[example]");
        assertThat(backends.requests).isEmpty();
    }

    @Test
    void aProfileOfTheSpecificationItselfIsLeftToTheValidator() {
        backends.withManaged();

        ValidationView view = validate(Samples.PATIENT, FhirVersion.R4, "http://hl7.org/fhir/StructureDefinition/Patient",
                "with-ig", null);

        assertThat(view.state()).isEqualTo("valid");
    }

    @Test
    void aProfileInTheSuitesProfilesFolderCountsAsDefined() throws Exception {
        backends.withManaged();
        Path profiles = fixture.workbench.workspace().root().resolve("plain").resolve("Profiles");
        Files.createDirectories(profiles);
        Files.writeString(profiles.resolve("StructureDefinition-local.json"), WorkbenchFixture.definition("local",
                "http://local.example.org/StructureDefinition/local", "Local", "Patient", "resource", "constraint"));

        ValidationView view = validate(Samples.PATIENT, FhirVersion.R4, "http://local.example.org/StructureDefinition/local",
                "plain", null);

        assertThat(view.state()).isEqualTo("valid");
    }

    @Test
    void anIgThatCannotBeResolvedStopsTheValidationInsteadOfValidatingWithFewerDefinitions() {
        backends.withManaged();
        fixture.workbench.igs().create(new IgEntry("missing", "Missing", IgSource.ofPackage("no.such.ig#9.9.9"), null, null));
        fixture.workbench.suites().create(new Suite("broken", "broken", "R4", List.of("missing"), null, null));

        ValidationView view = validate(Samples.PATIENT, FhirVersion.R4, null, "broken", null);

        assertThat(view.state()).isEqualTo("not-validated");
        assertThat(view.reason()).contains("The IG 'missing' of the suite 'broken' cannot be resolved")
                .contains("nothing is validated against fewer definitions");
        assertThat(backends.requests).isEmpty();
    }

    // ---- the negative control

    @Test
    void aValidatorProvesThatItValidatesWithAValidAndAnInvalidTestScript() {
        backends.withManaged();

        ValidatorCheck check = validators.check("managed");

        assertThat(check.ready()).isTrue();
        assertThat(check.versions()).extracting(ValidatorCheck.VersionCheck::version).containsExactly("R4", "R5");
        assertThat(check.versions()).allSatisfy(v -> {
            assertThat(v.valid().state()).isEqualTo("valid");
            assertThat(v.invalid().state()).isEqualTo("invalid");
        });
    }

    @Test
    void aValidatorThatCallsEverythingValidIsNotReady() {
        validators.create(attach("yes-man", "R4", "http://localhost:8082"));
        backends.attached.put("yes-man", request -> new ValidationResult(List.of()));

        ValidatorCheck check = validators.check("yes-man");

        assertThat(check.ready()).isFalse();
        assertThat(check.versions()).singleElement().satisfies(v -> assertThat(v.ready()).isFalse());
        assertThat(check.problems()).singleElement().asString().contains("FHIR R4", "validates nothing");
    }

    @Test
    void aValidatorThatCannotBeReachedIsNotReadyAndSaysWhy() {
        validators.create(attach("down", "R4", "http://localhost:1"));

        ValidatorCheck check = validators.check("down");

        assertThat(check.ready()).isFalse();
        assertThat(check.problems()).hasSize(2).allSatisfy(p -> assertThat(p).contains("not-validated"));
    }
}
