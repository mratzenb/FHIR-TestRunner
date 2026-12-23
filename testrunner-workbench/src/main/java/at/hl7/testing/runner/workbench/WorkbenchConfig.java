package at.hl7.testing.runner.workbench;

import at.hl7.testing.runner.core.config.HttpConfig;
import at.hl7.testing.runner.core.config.PackagesConfig;
import at.hl7.testing.runner.core.config.ReportingConfig;
import at.hl7.testing.runner.workbench.explore.EvaluationLimits;
import jakarta.annotation.Nonnull;
import jakarta.annotation.Nullable;

import java.nio.file.Path;
import java.util.List;

/**
 * What is global to a workbench (ADR-0032): the workspace, where packages come from, how requests are sent, which headers
 * are secret, and the bounds of an evaluation. Server profiles, IG entries and suites are in the workspace, not here.
 *
 * @param workspace     the workspace folder, created if it does not exist
 * @param packages      the package cache and the registries IGs are resolved from, as for a run
 * @param http          the timeouts of the HTTP client, for requests and package downloads; the explorer never follows
 *                      a redirect, whatever {@code followRedirects} says (ADR-0031)
 * @param redactHeaders the headers whose values are masked in the communication log and in what the API returns, and that
 *                      a server profile may only set by a reference to an environment variable; default
 *                      {@link ReportingConfig#DEFAULT_REDACT_HEADERS}
 * @param evaluation    the bounds of an evaluation
 */
public record WorkbenchConfig(@Nonnull Path workspace, @Nonnull PackagesConfig packages, @Nonnull HttpConfig http,
                              @Nonnull List<String> redactHeaders, @Nonnull EvaluationLimits evaluation) {

    public WorkbenchConfig(@Nonnull Path workspace, @Nullable PackagesConfig packages, @Nullable HttpConfig http,
                           @Nullable List<String> redactHeaders, @Nullable EvaluationLimits evaluation) {
        this.workspace = workspace;
        this.packages = packages == null ? PackagesConfig.defaults() : packages;
        this.http = http == null ? HttpConfig.defaults() : http;
        this.redactHeaders = redactHeaders == null ? ReportingConfig.DEFAULT_REDACT_HEADERS
                : List.copyOf(redactHeaders);
        this.evaluation = evaluation == null ? EvaluationLimits.defaults() : evaluation;
    }

    /** The defaults for a workspace. */
    @Nonnull
    public static WorkbenchConfig of(@Nonnull Path workspace) {
        return new WorkbenchConfig(workspace, null, null, null, null);
    }
}
