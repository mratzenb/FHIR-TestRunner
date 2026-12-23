package at.hl7.testing.runner.workbench.run;

import jakarta.annotation.Nonnull;

/**
 * How far a run is: the TestScripts it runs and what became of them. {@code total} is what the selection left; {@code running}
 * and {@code finished} together are at most that. A run that did not start some of them (stopped, fail-fast) has them as
 * {@code skip} once it has ended.
 *
 * @param total    how many TestScripts the run runs or checks
 * @param running  how many are running now
 * @param finished how many have ended, whatever the outcome
 * @param pass     how many ended with {@code pass}
 * @param fail     how many ended with {@code fail}
 * @param error    how many ended with {@code error}
 * @param skip     how many ended with {@code skip}
 */
public record RunCounts(int total, int running, int finished, int pass, int fail, int error, int skip) {

    /** Nothing known: a run folder without a result. */
    @Nonnull
    public static RunCounts none() {
        return new RunCounts(0, 0, 0, 0, 0, 0, 0);
    }
}
