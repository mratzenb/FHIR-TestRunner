package at.hl7.testing.runner.workbench.validate;

import at.hl7.testing.runner.core.model.Body;
import at.hl7.testing.runner.core.model.FhirVersion;
import at.hl7.testing.runner.core.spi.ProfileValidator;
import at.hl7.testing.runner.core.spi.ValidationRequest;
import at.hl7.testing.runner.core.spi.ValidationResult;
import at.hl7.testing.runner.core.spi.ValidatorUnavailableException;
import at.hl7.testing.runner.workbench.WorkbenchFixture;
import at.hl7.testing.runner.workbench.workspace.ValidatorProfile;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The validator a run uses (ADR-0028 P3): the runner's port, routed as authoring is – the attached validators of the request's FHIR
 * version, then the managed one – so the editor and a run agree on what <em>valid</em> means, and a request that nobody can answer is
 * an error of that assertion, never a pass.
 */
class RunValidatorTest {

    static final ValidationRequest R4 = new ValidationRequest(Body.json("{\"resourceType\":\"Patient\"}"), FhirVersion.R4,
            "http://example.org/p", null, List.of());
    static final ValidationRequest R5 = new ValidationRequest(Body.json("{\"resourceType\":\"Patient\"}"), FhirVersion.R5,
            "http://example.org/p", null, List.of());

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
    }

    @AfterEach
    void stop() {
        fixture.close();
    }

    @Test
    void withoutAValidatorTheRunnersPortIsDisabledAndAnAnswerIsRefusedNeverGiven() {
        ProfileValidator forRun = validators.forRun();

        assertThat(forRun.isEnabled()).isFalse();
        assertThat(forRun.description()).startsWith("disabled");
        assertThat(forRun.configurationProblems()).isEmpty();
        assertThatThrownBy(() -> forRun.validate(R4)).isInstanceOf(ValidatorUnavailableException.class)
                .hasMessageContaining("There is no validator for FHIR R4");
    }

    @Test
    void anAttachedValidatorAnswersForItsVersionAndForNoOther() {
        validators.create(new ValidatorProfile("v4", "Validator v4", "attach", "R4", "http://localhost:8082", List.of(), false,
                null));
        backends.attached.put("v4", request -> new ValidationResult(List.of()));
        ProfileValidator forRun = validators.forRun();

        assertThat(forRun.isEnabled()).isTrue();
        assertThat(forRun.description()).contains("attached 'v4' (FHIR R4)");
        assertThat(forRun.validate(R4).isValid()).isTrue();
        assertThat(backends.requests).hasSize(1);
        assertThatThrownBy(() -> forRun.validate(R5)).isInstanceOf(ValidatorUnavailableException.class)
                .hasMessageContaining("There is no validator for FHIR R5").hasMessageContaining("attached validators are for [R4]");
    }

    @Test
    void whenAnAttachedValidatorRefusesTheManagedOneIsAskedAndAllReasonsAreKeptIfNoneAnswers() {
        validators.create(new ValidatorProfile("v4", "Validator v4", "attach", "R4", "http://localhost:8082", List.of("x#1"),
                false, null));
        backends.withManaged();
        backends.attached.put("v4", request -> {
            throw new ValidatorUnavailableException("it does not declare the IG of the suite");
        });
        ProfileValidator forRun = validators.forRun();

        assertThat(forRun.validate(R4).isValid()).as("the managed validator answered").isTrue();
        assertThat(backends.requests).as("the attached validator was asked first, then the managed one").hasSize(2);

        backends.managed = request -> {
            throw new ValidatorUnavailableException("the jar is gone");
        };
        assertThatThrownBy(() -> forRun.validate(R4)).isInstanceOf(ValidatorUnavailableException.class)
                .hasMessageContaining("Validator v4: it does not declare the IG of the suite")
                .hasMessageContaining("the managed validator: the jar is gone");
    }

    @Test
    void aValidatorThatFailsIsAReasonNotACrashAndAnInvalidResourceIsAnAnswer() {
        backends.withManaged();
        backends.managed = request -> {
            throw new IllegalStateException("boom");
        };
        ProfileValidator forRun = validators.forRun();

        assertThatThrownBy(() -> forRun.validate(R4)).isInstanceOf(ValidatorUnavailableException.class)
                .hasMessageContaining("the managed validator' failed: java.lang.IllegalStateException: boom");

        backends.managed = request -> new ValidationResult(List.of(StubBackends.MISSING_STATUS));
        assertThat(forRun.validate(R4).isValid()).isFalse();
    }
}
