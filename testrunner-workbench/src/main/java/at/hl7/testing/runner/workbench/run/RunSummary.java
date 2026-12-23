package at.hl7.testing.runner.workbench.run;

import jakarta.annotation.Nonnull;
import jakarta.annotation.Nullable;

import java.util.List;

/**
 * A run in the history: a folder of the workspace's {@code runs/}, whoever made it – the workbench or the command line
 * (ADR-0030).
 *
 * @param id         the folder name, {@code run_<time>} or {@code check_<time>}
 * @param mode       {@code run} or {@code check}
 * @param state      {@code running}, {@code stopping}, {@code finished}, {@code stopped} (cancelled in the workbench),
 *                   {@code failed} (the runner failed; the reports were written as far as known) or {@code incomplete} (a
 *                   folder without a result: still running elsewhere, or it did not end)
 * @param startedAt  when it started
 * @param endedAt    when it ended
 * @param durationMs how long it took
 * @param outcome    {@code pass}, {@code fail}, {@code error} or {@code skip}, once it has a result
 * @param counts     how many TestScripts, and what became of them
 * @param suites     the suites it ran
 */
public record RunSummary(@Nonnull String id, @Nonnull String mode, @Nonnull String state, @Nonnull String startedAt,
                         @Nullable String endedAt, @Nullable Long durationMs, @Nullable String outcome,
                         @Nonnull RunCounts counts, @Nonnull List<String> suites) {

    public static final String RUNNING = "running";
    public static final String STOPPING = "stopping";
    public static final String FINISHED = "finished";
    public static final String STOPPED = "stopped";
    public static final String FAILED = "failed";
    public static final String INCOMPLETE = "incomplete";

    public RunSummary {
        suites = List.copyOf(suites);
    }
}
