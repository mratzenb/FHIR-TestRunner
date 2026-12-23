package at.hl7.testing.runner.workbench.run;

import jakarta.annotation.Nonnull;
import jakarta.annotation.Nullable;

/**
 * What a run may be told besides what it runs (ADR-0013, ADR-0008): the settings of {@code testrunner.execution} and
 * {@code testrunner.validation.validate-test-scripts} that a person changes from run to run. Absent means the runner's default.
 *
 * @param parallelism         how many TestScripts run at the same time, 1 to {@value #MAX_PARALLELISM}; default 1
 * @param timeoutSeconds      a limit for the whole run, in seconds; default none (ADR-0013)
 * @param testScriptTimeoutSeconds a limit for each TestScript, in seconds; default none
 * @param failFast            start no further TestScript after the first that fails or errors; default {@code false}
 * @param validateTestScripts whether each TestScript is validated against its FHIR version before it runs; default {@code true}
 *                            where a validator is available, else the validation of the TestScripts is left out (the
 *                            effective configuration says which)
 */
public record RunOptions(@Nullable Integer parallelism, @Nullable Long timeoutSeconds,
                         @Nullable Long testScriptTimeoutSeconds, @Nullable Boolean failFast,
                         @Nullable Boolean validateTestScripts) {

    /** The most TestScripts that run at the same time: a person's machine and the servers they test are not a load test. */
    public static final int MAX_PARALLELISM = 32;

    /** All defaults. */
    @Nonnull
    public static RunOptions defaults() {
        return new RunOptions(null, null, null, null, null);
    }
}
