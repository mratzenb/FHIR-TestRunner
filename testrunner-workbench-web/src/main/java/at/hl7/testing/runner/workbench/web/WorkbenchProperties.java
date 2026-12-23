package at.hl7.testing.runner.workbench.web;

import at.hl7.testing.runner.core.config.ValidatorMode;
import jakarta.annotation.Nonnull;
import jakarta.annotation.Nullable;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.net.URI;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;

/**
 * What is global to the process, bound from {@code workbench.*} (ADR-0032): the workspace, the access token, the package
 * registry and cache, the HTTP timeouts and the bounds of an evaluation. Servers, IGs and suites are in the workspace,
 * not here.
 *
 * @param workspace     the workspace folder, default the working directory; {@code --workspace=<dir>}
 * @param token         the access token of this start; random if absent, printed as a link at start
 * @param allowRemote   whether a bind address other than loopback is accepted, which needs a {@code token}; the workbench
 *                      never terminates TLS itself, so remote use means a proxy that does (ADR-0031)
 * @param allowedHosts  host names besides {@code 127.0.0.1}, {@code localhost} and {@code [::1]} that a request may be
 *                      addressed to, for a proxy or a container
 * @param packages      where IGs are resolved from, as for a run ({@code testrunner.packages.*})
 * @param http          the timeouts of requests to servers and of package downloads
 * @param redactHeaders the headers whose values are masked and that a server profile may only set by reference; default
 *                      {@code Authorization, Proxy-Authorization, Cookie, Set-Cookie}
 * @param evaluation    the bounds of an evaluation
 * @param validation    the managed validator (ADR-0035): the jar and how it runs; without {@code validator-jar} there is none and
 *                      validation needs a validator that is attached
 * @param generation    the limits of a generation (ADR-0037)
 * @param generators    the settings of each generator by its id ({@code workbench.generators.<id>.*}): a path of a command, the
 *                      URL of a service; {@code enabled} turns on one that does not work on this machine only
 */
@ConfigurationProperties("workbench")
public record WorkbenchProperties(@Nullable Path workspace, @Nullable String token, boolean allowRemote,
                                  @Nullable List<String> allowedHosts, @Nullable Packages packages,
                                  @Nullable Http http, @Nullable List<String> redactHeaders,
                                  @Nullable Evaluation evaluation, @Nullable Validation validation,
                                  @Nullable Generation generation,
                                  @Nullable Map<String, Map<String, String>> generators) {

    /**
     * @param cacheDir the package cache, default {@code ~/.fhir/packages}
     * @param registry the package registry, default {@code https://packages.fhir.org}
     * @param ciBuild  the CI build server of IGs, default {@code https://build.fhir.org}
     */
    public record Packages(@Nullable Path cacheDir, @Nullable URI registry, @Nullable URI ciBuild) {
    }

    /**
     * @param connectTimeout default 10 s
     * @param requestTimeout default 60 s
     */
    public record Http(@Nullable Duration connectTimeout, @Nullable Duration requestTimeout) {
    }

    /**
     * @param timeout       how long an evaluation may take, default 5 s
     * @param threads       how many run at once, default 4
     * @param maxValues     how many values are returned, default 1000
     * @param maxCharacters how many characters of values are returned, default 1,000,000
     * @param maxBodyShown  how many characters of a body are shown, default 2,000,000
     */
    public record Evaluation(@Nullable Duration timeout, int threads, int maxValues, int maxCharacters,
                             int maxBodyShown) {
    }

    /**
     * @param enabled           default true; {@code false} switches validation off
     * @param mode              {@code server} (default) or {@code process}; {@code attach} is a validator profile of the workspace
     * @param validatorJar      the {@code validator_cli.jar}; none means no managed validator
     * @param javaExecutable    the java to start it with, default the one running the workbench
     * @param jvmArguments      arguments of the validator's JVM, e.g. {@code -Xmx4g}
     * @param terminologyServer the value of {@code -tx}, default {@code n/a}
     * @param locale            the language of the messages, default {@code en}
     * @param timeout           how long one validation may take, default 5 minutes
     */
    public record Validation(@Nullable Boolean enabled, @Nullable ValidatorMode mode, @Nullable Path validatorJar,
                             @Nullable Path javaExecutable, @Nullable List<String> jvmArguments,
                             @Nullable String terminologyServer, @Nullable String locale, @Nullable Duration timeout) {
    }

    /**
     * @param timeout               how long a generation may take before it is cancelled, default 2 minutes
     * @param maxArtifacts          the most artifacts a result may have, default 50
     * @param maxArtifactCharacters the most characters an artifact may have, default 1,000,000
     */
    public record Generation(@Nullable Duration timeout, int maxArtifacts, int maxArtifactCharacters) {
    }

    /** The workspace folder. */
    @Nonnull
    public Path workspaceOrDefault() {
        return workspace == null ? Path.of(".") : workspace;
    }

    /** The extra host names a request may be addressed to. */
    @Nonnull
    public List<String> allowedHostsOrNone() {
        return allowedHosts == null ? List.of() : allowedHosts;
    }
}
