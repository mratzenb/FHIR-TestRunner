package at.hl7.testing.runner.workbench.run;

import jakarta.annotation.Nonnull;
import jakarta.annotation.Nullable;

import java.util.List;

/**
 * A run with its TestScripts, running or ended (ADR-0030). While it runs the TestScripts are {@code waiting}, {@code running} or
 * {@code finished} and only the finished ones have phases; follow the events for what happens between.
 *
 * @param id              the folder name, {@code run_<time>} or {@code check_<time>}
 * @param mode            {@code run} or {@code check}
 * @param state           see {@link RunSummary#state()}
 * @param startedAt       when it started
 * @param endedAt         when it ended
 * @param durationMs      how long it took
 * @param outcome         the worst outcome of its TestScripts, once it has a result
 * @param error           why the runner failed, for {@code failed}
 * @param counts          how many TestScripts, and what became of them
 * @param suites          the suites it ran
 * @param servers         the base URLs of the servers it ran against
 * @param testScripts     its TestScripts in the order of the run
 * @param report          whether {@code report.html} exists
 * @param effectiveConfig whether {@code effective-config.yml} exists: the configuration the run ran with
 * @param log             whether {@code testrunner.log} exists
 */
public record RunView(@Nonnull String id, @Nonnull String mode, @Nonnull String state, @Nonnull String startedAt,
                      @Nullable String endedAt, @Nullable Long durationMs, @Nullable String outcome,
                      @Nullable String error, @Nonnull RunCounts counts, @Nonnull List<String> suites,
                      @Nonnull List<String> servers, @Nonnull List<TestScriptView> testScripts, boolean report,
                      boolean effectiveConfig, boolean log) {

    public RunView {
        suites = List.copyOf(suites);
        servers = List.copyOf(servers);
        testScripts = List.copyOf(testScripts);
    }
}
