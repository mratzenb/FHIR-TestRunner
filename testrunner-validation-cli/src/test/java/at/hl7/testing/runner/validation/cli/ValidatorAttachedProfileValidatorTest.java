package at.hl7.testing.runner.validation.cli;

import at.hl7.testing.runner.core.config.AttachConfig;
import at.hl7.testing.runner.core.config.ValidationConfig;
import at.hl7.testing.runner.core.config.ValidatorMode;
import at.hl7.testing.runner.core.model.Body;
import at.hl7.testing.runner.core.model.FhirVersion;
import at.hl7.testing.runner.core.spi.ProfileValidator;
import at.hl7.testing.runner.core.spi.ValidationRequest;
import at.hl7.testing.runner.core.spi.ValidationResult;
import at.hl7.testing.runner.core.spi.ValidatorUnavailableException;
import at.hl7.testing.runner.testsupport.FakeValidatorJar;
import at.hl7.testing.runner.testsupport.FakeValidatorServer;
import at.hl7.testing.runner.testsupport.StallingServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

/**
 * Attach mode (ADR-0035): a validator server that somebody else started, here the fake as a process of its own. The
 * adapter only talks to it – it never starts it, stops it or falls back to a process – and uses it only for the FHIR
 * version and the IGs it declares.
 */
class ValidatorAttachedProfileValidatorTest {

    static final String PROFILE = "https://example.org/StructureDefinition/a-profile";
    static final String VALID = "{\"resourceType\":\"Patient\"}";
    static final String INVALID = "{\"resourceType\":\"Patient\",\"x\":\"" + FakeValidatorJar.INVALID_MARKER + "\"}";
    static final String CORE = "hl7.at.fhir.core.r4#2.0.0";
    static final String OTHER = "example.ig#1.0.0";

    @TempDir
    Path dir;
    FakeValidatorServer server;
    ValidatorAttachedProfileValidator validator;

    @BeforeEach
    void start() {
        server = FakeValidatorServer.start(dir, "-version", "4.0", "-ig", CORE);
    }

    @AfterEach
    void stop() {
        if (validator != null) {
            validator.close();
        }
        server.close();
    }

    ValidationConfig config(URI url, String version, String... igs) {
        return config(url, version, false, igs);
    }

    ValidationConfig config(URI url, String version, boolean allowRemote, String... igs) {
        return ValidationConfig.defaults().withMode(ValidatorMode.ATTACH)
                .withAttach(new AttachConfig(url, version, List.of(igs), allowRemote))
                .withExtraArguments(List.of());
    }

    ValidatorAttachedProfileValidator attached(String version, String... igs) {
        validator = new ValidatorAttachedProfileValidator(config(server.url(), version, igs));
        return validator;
    }

    static ValidationRequest request(String json, FhirVersion version, Path profilesDir, String... igs) {
        return new ValidationRequest(Body.json(json), version, PROFILE, profilesDir, List.of(igs));
    }

    @Test
    void validatesWithTheServerThatIsAlreadyRunning() {
        attached("R4", CORE);

        ValidationResult valid = validator.validate(request(VALID, FhirVersion.R4, null, CORE));
        ValidationResult invalid = validator.validate(request(INVALID, FhirVersion.R4, null, CORE));
        ValidationResult baseOnly = validator.validate(new ValidationRequest(Body.json(VALID), FhirVersion.R4, null,
                null, List.of()));

        assertThat(valid.isValid()).isTrue();
        assertThat(invalid.errors()).singleElement()
                .satisfies(e -> assertThat(e.message()).contains("fake error 1 against " + PROFILE));
        assertThat(baseOnly.isValid()).isTrue();
        assertThat(server.validations()).containsExactly("validate " + PROFILE + " application/fhir+json",
                "validate " + PROFILE + " application/fhir+json", "validate null application/fhir+json");
        assertThat(server.log().stream().filter(l -> l.startsWith("start"))).as("started by nobody but the test")
                .singleElement().isEqualTo("start -version 4.0 -ig " + CORE);
    }

    @Test
    void neverStopsTheServerNotEvenWhenClosed() {
        attached("R4", CORE);
        validator.validate(request(VALID, FhirVersion.R4, null, CORE));

        validator.close();

        assertThat(server.isRunning()).isTrue();
        assertThat(server.log()).doesNotContain("stop");
        assertThatThrownBy(() -> validator.validate(request(VALID, FhirVersion.R4, null, CORE)))
                .isInstanceOf(ValidatorUnavailableException.class).hasMessageContaining("closed");
    }

    @Test
    void anotherFhirVersionIsNotValidatedAndNeverAgainstTheWrongOne() {
        attached("R4", CORE);

        assertThatThrownBy(() -> validator.validate(request(VALID, FhirVersion.R5, null)))
                .isInstanceOf(ValidatorUnavailableException.class)
                .hasMessageContaining("Not validated")
                .hasMessageContaining("is for FHIR R4")
                .hasMessageContaining("no validator for FHIR R5")
                .hasMessageContaining(server.url().toString());
        assertThat(server.validations()).as("nothing was sent to the server").isEmpty();
    }

    @Test
    void theVersionIsReadAsInASuiteHasIt() {
        attached("4.0.1", CORE);

        assertThat(validator.validate(request(VALID, FhirVersion.R4, null, CORE)).isValid()).isTrue();
    }

    @Test
    void aSuiteWithAnIgTheServerDoesNotDeclareIsNotValidated() {
        attached("R4", CORE);

        assertThatThrownBy(() -> validator.validate(request(VALID, FhirVersion.R4, null, CORE, OTHER)))
                .isInstanceOf(ValidatorUnavailableException.class)
                .hasMessageContaining("Not validated")
                .hasMessageContaining("does not declare the IG " + OTHER)
                .hasMessageContaining("declares [" + CORE + "]");
        assertThat(server.validations()).as("never against fewer definitions than the suite has").isEmpty();
    }

    @Test
    void aServerThatDeclaresMoreIgsThanTheSuiteNeedsIsUsed() {
        attached("R4", CORE, OTHER);

        assertThat(validator.validate(request(VALID, FhirVersion.R4, null, OTHER)).isValid()).isTrue();
        assertThat(validator.validate(request(VALID, FhirVersion.R4, null)).isValid()).as("no IG needed").isTrue();
    }

    @Test
    void aServerDeclaringNoIgsServesSuitesWithoutIgs() {
        attached("R4");

        assertThat(validator.validate(request(VALID, FhirVersion.R4, null)).isValid()).isTrue();
        assertThatThrownBy(() -> validator.validate(request(VALID, FhirVersion.R4, null, CORE)))
                .hasMessageContaining("does not declare the IG " + CORE).hasMessageContaining("declares none");
    }

    @Test
    void aProfilesFolderOfTheSuiteIsAnIgOfItsOwnDeclaredByItsAbsolutePath() throws Exception {
        Path profiles = Files.createDirectories(dir.resolve("suite/Profiles"));
        attached("R4", CORE);

        assertThatThrownBy(() -> validator.validate(request(VALID, FhirVersion.R4, profiles, CORE)))
                .isInstanceOf(ValidatorUnavailableException.class)
                .hasMessageContaining("does not declare the IG " + profiles.toAbsolutePath().normalize());

        attached("R4", CORE, profiles.toAbsolutePath().toString() + "/../Profiles");
        assertThat(validator.validate(request(VALID, FhirVersion.R4, profiles, CORE)).isValid()).isTrue();
    }

    @Test
    void aProfilesFolderThatDoesNotExistIsNotAnIgAsForAValidatorTheRunnerStarts() {
        attached("R4", CORE);

        assertThat(validator.validate(request(VALID, FhirVersion.R4, dir.resolve("no/Profiles"), CORE)).isValid())
                .isTrue();
    }

    @Test
    void aProfileTheServerDoesNotKnowIsAnErrorNeverAPass() {
        attached("R4", CORE);

        assertThatThrownBy(() -> validator.validate(new ValidationRequest(Body.json(VALID), FhirVersion.R4,
                FakeValidatorJar.UNRESOLVABLE_PROFILE, null, List.of(CORE))))
                .isInstanceOf(ValidatorUnavailableException.class)
                .hasMessageContaining("The validator at " + server.url() + " could not validate the resource (HTTP 500)")
                .hasMessageContaining("Unable to resolve profile");
    }

    @Test
    void aServerThatIsGoneIsNotValidatedAndNotRestarted() {
        attached("R4", CORE);
        validator.validate(request(VALID, FhirVersion.R4, null, CORE));
        server.close();

        assertThatThrownBy(() -> validator.validate(request(VALID, FhirVersion.R4, null, CORE)))
                .isInstanceOf(ValidatorUnavailableException.class)
                .hasMessageContaining("The validator at " + server.url() + " cannot be reached")
                .hasMessageContaining("not started by the runner");
        assertThat(server.isRunning()).as("no restart").isFalse();
    }

    @Test
    void aServerThatDoesNotAnswerInTimeIsLeftRunning() {
        validator = new ValidatorAttachedProfileValidator(new ValidationConfig(true, ValidatorMode.ATTACH, null, null,
                null, null, null, Duration.ofSeconds(1), true, null, null,
                new AttachConfig(server.url(), "R4", List.of(CORE), false)));
        String hang = "{\"resourceType\":\"Patient\",\"x\":\"" + FakeValidatorJar.HANG_MARKER + "\"}";

        assertThatThrownBy(() -> validator.validate(request(hang, FhirVersion.R4, null, CORE)))
                .isInstanceOf(ValidatorUnavailableException.class)
                .hasMessageContaining("did not answer within PT1S")
                .hasMessageContaining("testrunner.validation.timeout");
        assertThat(server.isRunning()).as("it is not the runner's to end").isTrue();
    }

    @Test
    void anAnswerThatStallsHalfWayIsNotWaitedForLongerThanTheTimeout() {
        try (StallingServer stalling = StallingServer.start()) {
            validator = new ValidatorAttachedProfileValidator(new ValidationConfig(true, ValidatorMode.ATTACH, null, null,
                    null, null, null, Duration.ofSeconds(1), true, null, null,
                    new AttachConfig(stalling.url(), "R4", List.of(CORE), false)));

            assertTimeoutPreemptively(Duration.ofSeconds(10), () ->
                    assertThatThrownBy(() -> validator.validate(request(VALID, FhirVersion.R4, null, CORE)))
                            .isInstanceOf(ValidatorUnavailableException.class)
                            .hasMessageContaining("did not answer within PT1S"));
        }
    }

    @Test
    void parallelValidationsAreAnsweredEachForItself() throws Exception {
        attached("R4", CORE);
        try (ExecutorService pool = Executors.newFixedThreadPool(6)) {
            List<Future<ValidationResult>> results = new ArrayList<>();
            for (int i = 0; i < 12; i++) {
                String json = i % 2 == 0 ? VALID : INVALID;
                results.add(pool.submit(() -> validator.validate(request(json, FhirVersion.R4, null, CORE))));
            }
            for (int i = 0; i < results.size(); i++) {
                assertThat(results.get(i).get().isValid()).isEqualTo(i % 2 == 0);
            }
        }
    }

    @Test
    void theConfigurationCheckNamesWhatIsMissing() {
        assertThat(new ValidatorAttachedProfileValidator(config(null, null)).configurationProblems())
                .anyMatch(p -> p.startsWith("testrunner.validation.attach.url is not set"))
                .anyMatch(p -> p.startsWith("testrunner.validation.attach.fhir-version is not set"));
        assertThat(new ValidatorAttachedProfileValidator(config(server.url(), "R9")).configurationProblems())
                .singleElement().asString().startsWith("testrunner.validation.attach.fhir-version: Unknown FHIR version");
        assertThat(new ValidatorAttachedProfileValidator(config(URI.create("ftp://localhost/x"), "R4"))
                .configurationProblems()).singleElement().asString().contains("is no http(s) URL");
        assertThat(new ValidatorAttachedProfileValidator(config(server.url(), "R4", CORE)).configurationProblems())
                .as("a validator that answers, declared completely").isEmpty();
    }

    @Test
    void aServerThatDoesNotAnswerIsAProblemOfTheUrlBeforeTheRunStarts() {
        URI gone = server.url();
        server.close();

        assertThat(new ValidatorAttachedProfileValidator(config(gone, "R4")).configurationProblems())
                .singleElement().asString()
                .startsWith("testrunner.validation.attach.url " + gone + ": no validator server answers there")
                .contains("it is not started by the runner");
    }

    @Test
    void anotherMachineNeedsAnExplicitSetting() {
        URI remote = URI.create("http://validator.example.org:8082");

        assertThat(new ValidatorAttachedProfileValidator(config(remote, "R4")).configurationProblems())
                .singleElement().asString()
                .contains("testrunner.validation.attach.url", "is not on this machine", "validator.example.org",
                        "testrunner.validation.attach.allow-remote=true");
        assertThat(new ValidatorAttachedProfileValidator(config(URI.create("http://127.0.0.1:1"), "R4"))
                .configurationProblems()).as("loopback is local, but nobody listens on port 1")
                .singleElement().asString().contains("no validator server answers there");
        assertThat(new ValidatorAttachedProfileValidator(config(URI.create("http://[::1]:1"), "R4"))
                .configurationProblems()).singleElement().asString().doesNotContain("not on this machine");
        assertThat(new ValidatorAttachedProfileValidator(config(remote, "R4", true)).configurationProblems())
                .as("allowed, so only reachability is left").noneMatch(p -> p.contains("not on this machine"));
    }

    @Test
    void theFactoryCreatesItByModeAndDisabledStaysDisabled() {
        ValidationConfig config = config(server.url(), "R4", CORE);

        try (AutoCloseable created = (AutoCloseable) ProfileValidators.create(config)) {
            assertThat(created).isInstanceOf(ValidatorAttachedProfileValidator.class);
            assertThat(((ProfileValidator) created).isEnabled()).isTrue();
            assertThat(((ProfileValidator) created).description()).contains("already running at " + server.url(),
                    "not started or stopped by the runner");
        } catch (Exception e) {
            throw new AssertionError(e);
        }
        assertThat(ProfileValidators.create(new ValidationConfig(false, ValidatorMode.ATTACH, null, null, null, null,
                null, null, false, null, null, config.attach()))).isSameAs(ProfileValidator.DISABLED);
        assertThat(ProfileValidators.problems(config)).isEmpty();
        assertThat(ProfileValidators.problems(config(URI.create("http://localhost:1"), "R4")))
                .singleElement().asString().contains("testrunner.validation.attach.url");
    }

    @Test
    void noJarIsNeededInAttachMode() {
        ValidationConfig config = config(server.url(), "R4");

        assertThat(config.validatorJar()).isNull();
        assertThat(new ValidatorAttachedProfileValidator(config).configurationProblems()).isEmpty();
    }

    @Test
    void anIgIsTheSameWhetherWrittenAsPackageOrPath() {
        assertThat(ValidatorAttachedProfileValidator.normalize(" " + CORE + " ")).isEqualTo(CORE);
        assertThat(ValidatorAttachedProfileValidator.normalize("Profiles/../Profiles"))
                .isEqualTo(Path.of("Profiles").toAbsolutePath().toString());
        assertThat(ValidatorAttachedProfileValidator.normalize("hl7.at.fhir.core.r4#2.1.x")).isEqualTo("hl7.at.fhir.core.r4#2.1.x");
        assertThat(ValidatorAttachedProfileValidator.normalize("current")).as("a folder named like a version")
                .isEqualTo(Path.of("current").toAbsolutePath().toString());
    }
}
