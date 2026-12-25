package at.hl7.testing.runner.core.engine;

import at.hl7.testing.runner.core.model.FhirVersion;
import at.hl7.testing.runner.core.model.TestDefinition;
import at.hl7.testing.runner.core.model.TestScript;
import at.hl7.testing.runner.core.report.PhaseKind;
import at.hl7.testing.runner.core.report.PhaseResult;
import at.hl7.testing.runner.core.report.TestScriptResult;
import at.hl7.testing.runner.core.source.LoadedTestScript;
import at.hl7.testing.runner.core.source.TestScriptSource;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

/**
 * Builds the {@link TestScriptResult} of a TestScript, also of one that was not loaded, did not start or did not end. A
 * TestScript that is not loaded is named after its file.
 */
final class TestScriptResults {

    private final Clock clock;

    TestScriptResults(Clock clock) {
        this.clock = clock;
    }

    /** @param fhirServers the base URLs of the servers it ran against, empty if it did not run */
    TestScriptResult of(int index, LoadedTestScript loaded, List<String> fhirServers, Instant started,
                        List<PhaseResult> phases) {
        TestScript testScript = loaded.testScript();
        return new TestScriptResult(index, loaded.source().suite().name(), testScript.displayName(),
                testScript.url() != null ? testScript.url() : loaded.source().file().toString(), loaded.source().file(),
                testScript.fhirVersion(), fhirServers, started, since(started), phases);
    }

    /**
     * The result of a TestScript that ended with an error before it was loaded, or with an unexpected one.
     *
     * @param version its FHIR version, {@code null} if it is not known
     * @param phase   the name of the phase that is the {@code error}
     */
    TestScriptResult notLoaded(int index, TestScriptSource source, FhirVersion version, Instant started, String phase,
                               String message) {
        return unnamed(index, source, version, started,
                PhaseResult.error(PhaseKind.LOAD, phase, since(started), message));
    }

    /** The result of a TestScript that did not start: {@code skip} with the reason. */
    TestScriptResult notStarted(int index, TestScriptSource source, String reason) {
        return unnamed(index, source, null, clock.instant(),
                PhaseResult.skipped(PhaseKind.LOAD, "Load", 0, "Not started: " + reason));
    }

    /** The result of a TestScript that was still running when the reports were written: {@code error} with the reason. */
    TestScriptResult notEnded(int index, TestScriptSource source, String reason) {
        return unnamed(index, source, null, clock.instant(),
                PhaseResult.error(PhaseKind.LOAD, "Load", Duration.ZERO, "Did not end: " + reason));
    }

    private static TestScriptResult unnamed(int index, TestScriptSource source, FhirVersion version, Instant started,
                                            PhaseResult phase) {
        return new TestScriptResult(index, source.suite().name(), source.baseName(), source.file().toString(),
                source.file(), version, List.of(), started, phase.duration(), List.of(phase));
    }

    /** One skipped phase per test, with the reason. */
    static List<PhaseResult> skipped(List<TestDefinition> tests, String reason) {
        return tests.stream().map(t -> PhaseResult.skipped(PhaseKind.TEST, t.name(), t.assertionCount(), reason)).toList();
    }

    /** The time since then. */
    Duration since(Instant started) {
        return Duration.between(started, clock.instant());
    }
}
