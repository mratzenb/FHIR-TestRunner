package at.hl7.testing.runner.workbench.run;

import jakarta.annotation.Nonnull;
import jakarta.annotation.Nullable;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * A run to start, or to look at before it starts (ADR-0028 P3, ADR-0030).
 *
 * @param suites      the suites to run, by name, in this order; at least one
 * @param server      the server profile every suite runs against; if absent each suite runs against the server it is bound to
 * @param mode        {@code run} (default) sends the requests; {@code check} loads and checks the TestScripts and sends nothing, as
 *                    {@code --check} does (ADR-0014)
 * @param testScripts globs that select TestScripts by file name, name or url, as {@code testrunner.select.test-scripts};
 *                    empty selects all
 * @param tests       globs that select tests by name, as {@code testrunner.select.tests}; setup and teardown always run
 * @param options     the limits and switches of the run
 * @param secrets     the values of environment variables that the server profile refers to and the environment does not have:
 *                    "asked for at the start of the run and kept in memory only" (ADR-0032). Write-only: never returned,
 *                    never written to the workspace, the effective configuration or a log
 */
public record StartRun(@Nonnull List<String> suites, @Nullable String server, @Nonnull String mode,
                       @Nonnull List<String> testScripts, @Nonnull List<String> tests, @Nonnull RunOptions options,
                       @Nonnull Map<String, String> secrets) {

    public static final String RUN = "run";
    public static final String CHECK = "check";

    public StartRun(@Nullable List<String> suites, @Nullable String server, @Nullable String mode,
                    @Nullable List<String> testScripts, @Nullable List<String> tests, @Nullable RunOptions options,
                    @Nullable Map<String, String> secrets) {
        this.suites = suites == null ? List.of() : List.copyOf(suites);
        this.server = server == null || server.isBlank() ? null : server.trim();
        this.mode = mode == null || mode.isBlank() ? RUN : mode.trim();
        this.testScripts = testScripts == null ? List.of() : List.copyOf(testScripts);
        this.tests = tests == null ? List.of() : List.copyOf(tests);
        this.options = options == null ? RunOptions.defaults() : options;
        Map<String, String> given = new LinkedHashMap<>();
        if (secrets != null) {
            secrets.forEach((name, value) -> {
                if (name != null && value != null) {
                    given.put(name, value);
                }
            });
        }
        this.secrets = Collections.unmodifiableMap(given);
    }

    /** A run of these suites with everything else at its default. */
    @Nonnull
    public static StartRun of(@Nonnull String... suites) {
        return new StartRun(List.of(suites), null, null, null, null, null, null);
    }

    /** A copy against this server. */
    @Nonnull
    public StartRun onServer(@Nullable String serverId) {
        return new StartRun(suites, serverId, mode, testScripts, tests, options, secrets);
    }

    /** A copy in this mode, {@code run} or {@code check}. */
    @Nonnull
    public StartRun inMode(@Nonnull String newMode) {
        return new StartRun(suites, server, newMode, testScripts, tests, options, secrets);
    }

    /** A copy that selects these TestScripts and tests. */
    @Nonnull
    public StartRun selecting(@Nullable List<String> newTestScripts, @Nullable List<String> newTests) {
        return new StartRun(suites, server, mode, newTestScripts, newTests, options, secrets);
    }

    /** A copy with these options. */
    @Nonnull
    public StartRun withOptions(@Nonnull RunOptions newOptions) {
        return new StartRun(suites, server, mode, testScripts, tests, newOptions, secrets);
    }

    /** A copy with these secrets for this run. */
    @Nonnull
    public StartRun withSecrets(@Nonnull Map<String, String> newSecrets) {
        return new StartRun(suites, server, mode, testScripts, tests, options, newSecrets);
    }

    /** The request without its secrets: a value must not reach a log by accident. */
    @Override
    @Nonnull
    public String toString() {
        return "StartRun[suites=" + suites + ", server=" + server + ", mode=" + mode + ", testScripts=" + testScripts
                + ", tests=" + tests + ", options=" + options + ", secrets=" + secrets.keySet() + "]";
    }
}
