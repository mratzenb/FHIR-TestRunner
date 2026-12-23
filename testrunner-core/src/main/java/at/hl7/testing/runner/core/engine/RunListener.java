package at.hl7.testing.runner.core.engine;

import at.hl7.testing.runner.core.report.ActionFinished;
import at.hl7.testing.runner.core.report.RunResult;
import at.hl7.testing.runner.core.report.TestScriptResult;
import at.hl7.testing.runner.core.report.TestScriptStarted;
import jakarta.annotation.Nonnull;

/**
 * Is told about the progress of a run, e.g. to open a log file per run or to report progress elsewhere.
 *
 * <ul>
 *   <li>{@link #testScriptStarted}, {@link #actionFinished} and {@link #testScriptFinished} are called on the thread
 *       of the TestScript, so with parallel TestScripts they may be called from several threads at once; for one
 *       TestScript they come in order: started, its actions, finished.</li>
 *   <li>{@link #testScriptFinished} is also called for a TestScript that was not started (its result is {@code skip});
 *       {@link #testScriptStarted} is not.</li>
 *   <li>{@link #runFinished} is called exactly once for every run that started, whatever ended it – also after an
 *       unexpected exception, or on Ctrl-C.</li>
 *   <li>A listener that throws is logged; the run and the other listeners go on.</li>
 * </ul>
 */
public interface RunListener {

    default void runStarted(@Nonnull RunInfo run) {
    }

    /** A TestScript is about to be loaded; in check mode too. Not called for a TestScript that is not started. */
    default void testScriptStarted(@Nonnull RunInfo run, @Nonnull TestScriptStarted testScript) {
    }

    /**
     * An operation or assertion has ended, with the outcome it will have in the result. Called while the TestScript
     * runs, so never in check mode; problems outside an action (a fixture that could not be created) are in the
     * {@link #testScriptFinished result} only.
     */
    default void actionFinished(@Nonnull RunInfo run, @Nonnull ActionFinished action) {
    }

    default void testScriptFinished(@Nonnull RunInfo run, @Nonnull TestScriptResult result) {
    }

    default void runFinished(@Nonnull RunInfo run, @Nonnull RunResult result) {
    }
}
