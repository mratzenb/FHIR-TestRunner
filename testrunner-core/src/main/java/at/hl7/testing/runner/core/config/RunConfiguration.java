package at.hl7.testing.runner.core.config;

import at.hl7.testing.runner.core.model.FhirVersion;
import jakarta.annotation.Nonnull;
import jakarta.annotation.Nullable;

import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * The complete configuration of a test run. Immutable; absent values get their defaults.
 *
 * <p>This is the single input of the engine. It has no dependency on any framework, so it can be created in code
 * or bound from external properties (the Spring Boot auto-configuration binds it from {@code testrunner.*}).
 *
 * @param fhirServer the FHIR server the TestScripts are run against
 * @param suites     the TestScripts to run
 * @param http       HTTP client settings
 * @param execution  execution settings, e.g. parallelism
 * @param validation profile validation settings
 * @param reporting  result and log settings
 * @param packages   where suites read from FHIR packages come from
 * @param select     which of the TestScripts and tests of the suites run; default all
 */
public record RunConfiguration(@Nonnull FhirServerConfig fhirServer, @Nonnull List<SuiteConfig> suites,
                               @Nonnull HttpConfig http, @Nonnull ExecutionConfig execution,
                               @Nonnull ValidationConfig validation, @Nonnull ReportingConfig reporting,
                               @Nonnull PackagesConfig packages, @Nonnull SelectConfig select) {

    private static final Set<String> LEVELS = Set.of("TRACE", "DEBUG", "INFO", "WARN", "ERROR");

    public RunConfiguration(@Nullable FhirServerConfig fhirServer, @Nullable List<SuiteConfig> suites,
                            @Nullable HttpConfig http, @Nullable ExecutionConfig execution,
                            @Nullable ValidationConfig validation, @Nullable ReportingConfig reporting,
                            @Nullable PackagesConfig packages, @Nullable SelectConfig select) {
        fhirServer = fhirServer == null ? new FhirServerConfig(null, null, null) : fhirServer;
        suites = suites == null ? List.of() : List.copyOf(suites);
        http = http == null ? HttpConfig.defaults() : http;
        execution = execution == null ? ExecutionConfig.defaults() : execution;
        validation = validation == null ? ValidationConfig.defaults() : validation;
        reporting = reporting == null ? ReportingConfig.defaults() : reporting;
        packages = packages == null ? PackagesConfig.defaults() : packages;
        select = select == null ? SelectConfig.all() : select;
        this.fhirServer = fhirServer;
        this.suites = suites;
        this.http = http;
        this.execution = execution;
        this.validation = validation;
        this.reporting = reporting;
        this.packages = packages;
        this.select = select;
    }

    /** A copy with other suites, e.g. those of packages resolved to folders. */
    @Nonnull
    public RunConfiguration withSuites(@Nonnull List<SuiteConfig> newSuites) {
        return new RunConfiguration(fhirServer, newSuites, http, execution, validation, reporting, packages, select);
    }

    /** A copy that runs only the TestScripts and tests {@code newSelect} selects. */
    @Nonnull
    public RunConfiguration withSelect(@Nonnull SelectConfig newSelect) {
        return new RunConfiguration(fhirServer, suites, http, execution, validation, reporting, packages, newSelect);
    }

    /** The FHIR server of a suite: its own if configured, otherwise the one of the run. */
    @Nonnull
    public FhirServerConfig fhirServerOf(@Nonnull SuiteConfig suite) {
        return suite.fhirServer() != null && suite.fhirServer().baseUrl() != null ? suite.fhirServer() : fhirServer;
    }

    /**
     * Checks the configuration for problems that keep the run from starting.
     *
     * @return a description of each problem, empty if the configuration is usable
     */
    @Nonnull
    public List<String> problems() {
        List<String> problems = new ArrayList<>();
        if (suites.isEmpty()) {
            problems.add("No suite configured (testrunner.suites): there are no TestScripts to run");
        }
        problems.addAll(fhirServer.problems("testrunner.fhir-server"));
        for (int i = 0; i < suites.size(); i++) {
            SuiteConfig suite = suites.get(i);
            String prefix = "testrunner.suites[" + i + "]";
            if (suite.fhirServer() != null) {
                problems.addAll(suite.fhirServer().problems(prefix + ".fhir-server"));
            }
            suite.fhirServers().forEach((destination, server) -> {
                String property = prefix + ".fhir-servers." + destination;
                if (destination < 1) {
                    problems.add(property + ": a TestScript.destination index starts at 1");
                }
                if (server.base().isEmpty()) {
                    problems.add(property + ".base-url is not set");
                }
                problems.addAll(server.problems(property));
            });
            if (suite.packageId() != null) {
                if (suite.baseDir() != null) {
                    problems.add(prefix + " has both base-dir and package-id; a suite comes from one of them");
                }
                try {
                    suite.pinnedFhirVersion();
                } catch (IllegalArgumentException e) {
                    problems.add(prefix + ".fhir-version: " + e.getMessage() + " or AUTO");
                }
                continue; // the package itself is checked when it is resolved, before the run
            }
            if (suite.baseDir() == null) {
                problems.add(prefix + ".base-dir (or package-id) is not set");
            } else if (!Files.isDirectory(suite.resolvedTestScriptsDir())) {
                problems.add(prefix + ": TestScript folder " + suite.resolvedTestScriptsDir().toAbsolutePath()
                        + " does not exist");
            }
            try {
                if (suite.pinnedFhirVersion().isEmpty() && !suite.igs().isEmpty()) {
                    problems.add(prefix + ".igs is set, but fhir-version is AUTO: IG packages are bound to one FHIR"
                            + " version, so set " + prefix + ".fhir-version (e.g. R4)");
                }
            } catch (IllegalArgumentException e) {
                problems.add(prefix + ".fhir-version: " + e.getMessage() + " or AUTO");
            }
        }
        if (execution.parallelism() < 1) {
            problems.add("testrunner.execution.parallelism must be at least 1, is " + execution.parallelism());
        }
        ValueProblems.positive("testrunner.execution.timeout", execution.timeout(), "no limit", problems);
        ValueProblems.positive("testrunner.execution.test-script-timeout", execution.testScriptTimeout(), "no limit", problems);
        ValueProblems.positive("testrunner.http.connect-timeout", http.connectTimeout(), "the default", problems);
        ValueProblems.positive("testrunner.http.request-timeout", http.requestTimeout(), "the default", problems);
        ValueProblems.positive("testrunner.validation.timeout", validation.timeout(), "the default", problems);
        ValueProblems.positive("testrunner.validation.server.startup-timeout", validation.server().startupTimeout(),
                "the default", problems);
        ValueProblems.httpUrl("testrunner.packages.registry", packages.registry(), problems);
        ValueProblems.httpUrl("testrunner.packages.ci-build", packages.ciBuild(), problems);
        problems.addAll(select.problems("testrunner.select"));
        if (!LEVELS.contains(reporting.logFileLevel())) {
            problems.add("testrunner.reporting.log-file-level: unknown level '" + reporting.logFileLevel()
                    + "', known: " + LEVELS);
        }
        return problems;
    }

    /** The report formats that no writer in {@code available} produces. */
    @Nonnull
    public List<String> unknownFormats(@Nonnull Set<String> available) {
        return reporting.formats().stream().filter(f -> !available.contains(f))
                .map(f -> "testrunner.reporting.formats: unknown format '" + f + "', available: " + available)
                .toList();
    }

    /** Whether the FHIR versions of the configured suites are all supported by {@code supported}. */
    @Nonnull
    public List<String> unsupportedVersions(@Nonnull Set<FhirVersion> supported) {
        List<String> problems = new ArrayList<>();
        for (SuiteConfig suite : suites) {
            try {
                suite.pinnedFhirVersion()
                        .filter(v -> !supported.contains(v))
                        .ifPresent(v -> problems.add("Suite '" + suite.name() + "' needs FHIR " + v
                                + ", but only " + supported + " are available; add the module testrunner-fhir-"
                                + v.name().toLowerCase(Locale.ROOT) + " to the classpath"));
            } catch (IllegalArgumentException ignored) {
                // reported by problems()
            }
        }
        return problems;
    }
}
