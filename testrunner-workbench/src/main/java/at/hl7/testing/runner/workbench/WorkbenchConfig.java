package at.hl7.testing.runner.workbench;

import at.hl7.testing.runner.core.config.HttpConfig;
import at.hl7.testing.runner.core.config.PackagesConfig;
import at.hl7.testing.runner.core.config.ReportingConfig;
import at.hl7.testing.runner.core.config.ValidationConfig;
import at.hl7.testing.runner.workbench.explore.EvaluationLimits;
import at.hl7.testing.runner.workbench.generate.GenerationSettings;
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
 * @param validation    the settings of the managed validator ({@code workbench.validation.*}): the jar, its mode and arguments,
 *                      the terminology server; without a jar there is no managed validator, and what is validated needs a
 *                      validator that is attached (ADR-0035)
 * @param generation    the limits of a generation and the settings of each generator (ADR-0037)
 */
public record WorkbenchConfig(@Nonnull Path workspace, @Nonnull PackagesConfig packages, @Nonnull HttpConfig http,
                              @Nonnull List<String> redactHeaders, @Nonnull EvaluationLimits evaluation,
                              @Nonnull ValidationConfig validation, @Nonnull GenerationSettings generation) {

    public WorkbenchConfig(@Nonnull Path workspace, @Nullable PackagesConfig packages, @Nullable HttpConfig http,
                           @Nullable List<String> redactHeaders, @Nullable EvaluationLimits evaluation,
                           @Nullable ValidationConfig validation, @Nullable GenerationSettings generation) {
        this.workspace = workspace;
        this.packages = packages == null ? PackagesConfig.defaults() : packages;
        this.http = http == null ? HttpConfig.defaults() : http;
        this.redactHeaders = redactHeaders == null ? ReportingConfig.DEFAULT_REDACT_HEADERS
                : List.copyOf(redactHeaders);
        this.evaluation = evaluation == null ? EvaluationLimits.defaults() : evaluation;
        this.validation = validation == null ? ValidationConfig.defaults() : validation;
        this.generation = generation == null ? GenerationSettings.defaults() : generation;
    }

    /** A workbench without validation settings and generation settings of its own: no managed validator, no limits changed. */
    public WorkbenchConfig(@Nonnull Path workspace, @Nullable PackagesConfig packages, @Nullable HttpConfig http,
                           @Nullable List<String> redactHeaders, @Nullable EvaluationLimits evaluation) {
        this(workspace, packages, http, redactHeaders, evaluation, null, null);
    }

    /** The defaults for a workspace. */
    @Nonnull
    public static WorkbenchConfig of(@Nonnull Path workspace) {
        return new WorkbenchConfig(workspace, null, null, null, null);
    }
}
