package at.hl7.testing.runner.workbench.run;

import at.hl7.testing.runner.workbench.common.StreamEvent;
import jakarta.annotation.Nonnull;
import jakarta.annotation.Nullable;

/**
 * An event of a run, for the stream the web module serves (ADR-0030): {@code run-started}, {@code testscript-started},
 * {@code action-finished}, {@code testscript-finished} and one of the three that end the stream – {@code run-finished}
 * (also when the run ended by a limit or fail-fast, and whatever its outcome), {@code run-stopped} (cancelled) or
 * {@code run-failed} (the runner failed). The sequence number is the event id, so a client that reconnects asks for what it
 * missed. Every event carries the counters; the fields after them are those of the event that has them.
 *
 * @param sequence    1, 2, … within the run
 * @param type        the event
 * @param run         the run's id
 * @param at          when it happened
 * @param message     what happened, in words
 * @param counts      how far the run is
 * @param index       the TestScript's position in the run, for the events of a TestScript and an action
 * @param suite       its suite
 * @param testScript  its file name
 * @param phase       {@code load}, {@code setup}, {@code test} or {@code teardown}, for {@code action-finished}
 * @param phaseName   the name of the phase, for {@code action-finished}
 * @param kind        {@code operation} or {@code assert}, for {@code action-finished}
 * @param description what the action does, for {@code action-finished}
 * @param outcome     the outcome of the action, the TestScript or the run
 * @param requestId   the request behind the action: its exchange can be read
 * @param warning     for {@code action-finished}: the assertion holds but has something to say
 */
public record RunEvent(long sequence, @Nonnull String type, @Nonnull String run, @Nonnull String at,
                       @Nonnull String message, @Nonnull RunCounts counts, @Nullable Integer index,
                       @Nullable String suite, @Nullable String testScript, @Nullable String phase,
                       @Nullable String phaseName, @Nullable String kind, @Nullable String description,
                       @Nullable String outcome, @Nullable String requestId, @Nullable Boolean warning)
        implements StreamEvent {

    public static final String RUN_STARTED = "run-started";
    public static final String TESTSCRIPT_STARTED = "testscript-started";
    public static final String ACTION_FINISHED = "action-finished";
    public static final String TESTSCRIPT_FINISHED = "testscript-finished";
    public static final String RUN_FINISHED = "run-finished";
    public static final String RUN_STOPPED = "run-stopped";
    public static final String RUN_FAILED = "run-failed";

    @Override
    public boolean endsStream() {
        return type.equals(RUN_FINISHED) || type.equals(RUN_STOPPED) || type.equals(RUN_FAILED);
    }
}
