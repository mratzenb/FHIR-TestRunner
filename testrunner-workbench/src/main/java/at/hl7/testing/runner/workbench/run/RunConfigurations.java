package at.hl7.testing.runner.workbench.run;

import at.hl7.testing.runner.core.config.AttachConfig;
import at.hl7.testing.runner.core.config.ExecutionConfig;
import at.hl7.testing.runner.core.config.FhirServerConfig;
import at.hl7.testing.runner.core.config.OAuth2Config;
import at.hl7.testing.runner.core.config.ReportingConfig;
import at.hl7.testing.runner.core.config.RunConfiguration;
import at.hl7.testing.runner.core.config.SelectConfig;
import at.hl7.testing.runner.core.config.SuiteConfig;
import at.hl7.testing.runner.core.config.ValidationConfig;
import at.hl7.testing.runner.core.config.ValidatorMode;
import at.hl7.testing.runner.core.model.FhirVersion;
import at.hl7.testing.runner.core.spi.FhirVersionRegistry;
import at.hl7.testing.runner.workbench.WorkbenchConfig;
import at.hl7.testing.runner.workbench.common.References;
import at.hl7.testing.runner.workbench.common.WorkbenchException;
import at.hl7.testing.runner.workbench.ig.IgEntries;
import at.hl7.testing.runner.workbench.ig.UsedIg;
import at.hl7.testing.runner.workbench.server.ServerProfiles;
import at.hl7.testing.runner.workbench.suite.SuiteIgs;
import at.hl7.testing.runner.workbench.suite.SuiteUse;
import at.hl7.testing.runner.workbench.suite.SuiteView;
import at.hl7.testing.runner.workbench.suite.Suites;
import at.hl7.testing.runner.workbench.validate.ValidatorView;
import at.hl7.testing.runner.workbench.validate.Validators;
import at.hl7.testing.runner.workbench.workspace.IgEntry;
import at.hl7.testing.runner.workbench.workspace.OAuth2Profile;
import at.hl7.testing.runner.workbench.workspace.ServerProfile;
import at.hl7.testing.runner.workbench.workspace.Workspace;
import jakarta.annotation.Nonnull;
import jakarta.annotation.Nullable;

import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Builds the configuration of a run from the profiles of the workspace (ADR-0032): "the configuration of a run is built at its
 * start from the profiles, as an immutable {@code RunConfiguration}; problems come from {@code RunConfiguration.problems()} and are
 * shown before anything starts". The suites are the workspace's suites with the IGs resolved as a run resolves them
 * ({@link Suites#use}), the servers are the profiles with their references resolved from the environment and, for this run only,
 * from the secrets the person gave.
 *
 * <p>The configuration is built twice from one code path: once with the real values, to run, and once with every environment
 * variable left as its reference, to write as {@code effective-config.yml} (see {@link EffectiveConfig}).
 */
final class RunConfigurations {

    /** The most TestScripts that run at the same time; a person's machine and the servers they test are not a load test. */
    static final int MAX_PARALLELISM = RunOptions.MAX_PARALLELISM;

    private static final Pattern ENVIRONMENT_NAME = Pattern.compile("[A-Za-z_][A-Za-z0-9_]*");
    private static final List<String> FORMATS = List.of(ReportingConfig.JUNIT, ReportingConfig.SUMMARY,
            ReportingConfig.JSON, ReportingConfig.TESTREPORT, ReportingConfig.HTML);

    private final Workspace workspace;
    private final Suites suites;
    private final ServerProfiles servers;
    private final IgEntries igEntries;
    private final Validators validators;
    private final FhirVersionRegistry versions;
    private final WorkbenchConfig config;
    private final Function<String, String> environment;

    RunConfigurations(Workspace workspace, Suites suites, ServerProfiles servers, IgEntries igEntries,
                      Validators validators, FhirVersionRegistry versions, WorkbenchConfig config,
                      Function<String, String> environment) {
        this.workspace = workspace;
        this.suites = suites;
        this.servers = servers;
        this.igEntries = igEntries;
        this.validators = validators;
        this.versions = versions;
        this.config = config;
        this.environment = environment;
    }

    /** The folder the runs are written to, the same as the command line's: {@code <workspace>/runs}. */
    Path runsFolder() {
        return workspace.root().resolve("runs");
    }

    /**
     * What a run of the request would be.
     *
     * @param configuration  the configuration to run with, real values; {@code null} while there are problems
     * @param effectiveConfig the same with references, as written to {@code effective-config.yml}; {@code null} while a suite or
     *                        server cannot be resolved
     * @param problems       what keeps it from starting
     * @param warnings       what to know before it starts
     * @param missing        the environment variables that are not set
     * @param suites         the suites as the run would use them
     * @param check          whether nothing is sent
     */
    record Plan(@Nullable RunConfiguration configuration, @Nullable String effectiveConfig, List<String> problems,
                List<String> warnings, List<String> missing, List<PlannedSuite> suites, boolean check) {
    }

    /** Builds the plan; never throws for something wrong with the request: that is a problem of the plan. */
    Plan plan(@Nonnull StartRun request) {
        List<String> problems = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        Set<String> missing = new LinkedHashSet<>();
        boolean check = StartRun.CHECK.equals(request.mode());
        if (!check && !StartRun.RUN.equals(request.mode())) {
            problems.add("The mode is run or check, not '" + request.mode() + "'");
        }
        RunOptions options = request.options();
        problems.addAll(optionProblems(options));
        request.secrets().keySet().stream().filter(name -> !ENVIRONMENT_NAME.matcher(name).matches())
                .forEach(name -> problems.add("'" + name + "' is no environment variable name"));
        Function<String, String> real = name -> {
            String given = request.secrets().get(name);
            return given != null && !given.isEmpty() ? given : environment.apply(name);
        };

        List<String> names = request.suites();
        if (names.isEmpty()) {
            problems.add("Choose at least one suite to run");
        }
        if (new LinkedHashSet<>(names).size() != names.size()) {
            problems.add("A suite is chosen twice");
        }
        ServerProfile runServer = null;
        if (request.server() != null && !check) {
            runServer = find(request.server());
            if (runServer == null) {
                problems.add("There is no server '" + request.server() + "'");
            }
        }

        List<Chosen> chosen = new ArrayList<>();
        List<PlannedSuite> planned = new ArrayList<>();
        Map<String, List<String>> igNotes = new LinkedHashMap<>();
        Map<String, ServerProfile> used = new LinkedHashMap<>();
        for (String name : new LinkedHashSet<>(names)) {
            SuiteView view;
            try {
                view = suites.get(name);
            } catch (WorkbenchException e) {
                problems.add(e.getMessage());
                continue;
            }
            if (!view.exists()) {
                problems.add("The folder of the suite '" + name + "' does not exist (" + view.path() + ")");
                continue;
            }
            SuiteUse use = suites.use(name);
            if (!Files.isDirectory(use.folders().testScripts())) {
                problems.add("The suite '" + name + "' has no Test_Scripts folder (" + use.folders().testScripts() + ")");
            }
            use.problems().forEach(p -> problems.add("Suite '" + name + "': " + p));
            for (UsedIg ig : use.igs()) {
                if (!ig.resolved()) {
                    problems.add("The IG '" + ig.entryId() + "' of the suite '" + name + "' cannot be resolved ("
                            + String.join("; ", ig.problems()) + "): a run validates against all the suite's IGs or against"
                            + " none");
                }
            }
            FhirVersion pinned = use.folders().pinned();
            if (pinned == null && !use.igs().isEmpty()) {
                problems.add("The suite '" + name + "' uses IGs, so its FHIR version must be R4 or R5: AUTO cannot say which"
                        + " version the IGs are for");
            }
            ServerProfile server = runServer;
            if (server == null && !check && view.server() != null) {
                server = find(view.server());
                if (server == null) {
                    problems.add("The server '" + view.server() + "' of the suite '" + name + "' does not exist");
                }
            }
            if (server == null && !check && request.server() == null && view.server() == null) {
                if (view.fhirServers().isEmpty()) {
                    problems.add("The suite '" + name + "' has no server: bind one to the suite, or choose one for the run");
                } else {
                    warnings.add("The suite '" + name + "' has no server of its own: a TestScript that addresses one server is"
                            + " skipped unless its destination (1 if it names none) is one of the mapped ones, "
                            + view.fhirServers().keySet());
                }
            }
            Map<Integer, ServerProfile> mapped = mapped(name, view, check, problems, warnings, pinned);
            if (request.server() != null && !check && !mapped.isEmpty()) {
                warnings.add("The suite '" + name + "' maps the destination" + (mapped.size() > 1 ? "s " : " ")
                        + mapped.keySet() + " to servers; the server chosen for the run does not replace them, it serves the"
                        + " TestScripts whose destination is not mapped");
            }
            mapped.values().forEach(profile -> used.put(profile.id(), profile));
            if (server != null && server.fhirVersion() != null && pinned != null
                    && !server.fhirVersion().equalsIgnoreCase(pinned.name())) {
                warnings.add("The server '" + server.id() + "' is FHIR " + server.fhirVersion() + ", the suite '" + name
                        + "' is FHIR " + pinned.name());
            }
            if (server != null) {
                used.put(server.id(), server);
            }
            SuiteIgs igs = use.igs().isEmpty() ? null : suites.igs(name);
            planned.add(new PlannedSuite(name, view.fhirVersion(), server == null ? null : server.id(),
                    server == null ? null : server.baseUrl(), use.igSources(), igs == null ? null : igs.validatorCost(),
                    mapped.entrySet().stream().map(e -> new PlannedDestination(e.getKey(), e.getValue().id(),
                            e.getValue().baseUrl())).toList()));
            igNotes.put(name, igNotes(view, use));
            chosen.add(new Chosen(name, use, pinned, server, mapped));
        }

        // the server of the run, as one writes a configuration: the one every suite uses; a suite that uses another has its own
        ServerProfile defaultServer = runServer;
        if (defaultServer == null && !check && !chosen.isEmpty() && chosen.getFirst().server() != null
                && chosen.stream().allMatch(c -> c.server() != null && c.server().id().equals(chosen.getFirst().server().id()))) {
            defaultServer = chosen.getFirst().server();
        }
        Function<String, String> shown = name -> "${" + name + "}";
        List<SuiteConfig> realSuites = new ArrayList<>();
        List<SuiteConfig> shownSuites = new ArrayList<>();
        for (Chosen c : chosen) {
            boolean own = !check && c.server() != null && (defaultServer == null
                    || !c.server().id().equals(defaultServer.id()));
            realSuites.add(suite(c.name(), c.use(), c.pinned(), own ? server(c.server(), real, missing) : null,
                    servers(c.mapped(), real, missing)));
            shownSuites.add(suite(c.name(), c.use(), c.pinned(), own ? server(c.server(), shown, new LinkedHashSet<>())
                    : null, servers(c.mapped(), shown, new LinkedHashSet<>())));
        }
        FhirServerConfig runReal = defaultServer == null ? null : server(defaultServer, real, missing);
        FhirServerConfig runShown = defaultServer == null ? null : server(defaultServer, shown, new LinkedHashSet<>());
        if (!missing.isEmpty()) {
            String who = used.values().stream().map(s -> "'" + s.id() + "'").collect(Collectors.joining(", "));
            String them = missing.size() > 1 ? "them" : "it";
            problems.add("The environment variable" + (missing.size() > 1 ? "s " : " ") + String.join(", ", missing)
                    + (missing.size() > 1 ? " are" : " is") + " not set; the server profile" + (used.size() > 1 ? "s " : " ")
                    + who + (used.size() > 1 ? " refer to " : " refers to ") + them + ". Set " + them
                    + " before the workbench starts, or give the value for this run only");
        }

        ValidationSetup validation = validation(options, warnings);
        RunConfiguration realConfig = configuration(runReal, realSuites, options, request, validation.config());
        RunConfiguration shownConfig = configuration(runShown, shownSuites, options, request, validation.config());
        problems.addAll(configurationProblems(realConfig));
        problems.addAll(realConfig.unsupportedVersions(versions.versions()));
        if (!check || validation.config().validateTestScripts()) {
            problems.addAll(validators.forRun().configurationProblems());
        }
        boolean buildable = realSuites.size() == new LinkedHashSet<>(names).size() && !names.isEmpty();
        String effective = buildable ? EffectiveConfig.render(shownConfig, check, igNotes, validation.notes()) : null;
        return new Plan(problems.isEmpty() ? realConfig : null, effective, distinct(problems), List.copyOf(warnings),
                List.copyOf(missing), planned, check);
    }

    /**
     * What the problems of {@link RunConfiguration} add to the ones found already: those about a suite's folders, its FHIR version
     * the missing suites and the limits are said in words of the workbench above.
     */
    private static List<String> configurationProblems(RunConfiguration configuration) {
        return configuration.problems().stream()
                .filter(p -> !p.contains("fhir-version is AUTO") && !p.startsWith("No suite configured")
                        && !p.contains("TestScript folder") && !p.startsWith("testrunner.execution."))
                .toList();
    }

    private static List<String> distinct(List<String> problems) {
        return List.copyOf(new LinkedHashSet<>(problems));
    }

    private List<String> optionProblems(RunOptions options) {
        List<String> problems = new ArrayList<>();
        if (options.parallelism() != null && (options.parallelism() < 1 || options.parallelism() > MAX_PARALLELISM)) {
            problems.add("Parallelism is 1 to " + MAX_PARALLELISM + ", not " + options.parallelism());
        }
        if (options.timeoutSeconds() != null && options.timeoutSeconds() < 1) {
            problems.add("The run's time limit is at least 1 second; leave it out for no limit");
        }
        if (options.testScriptTimeoutSeconds() != null && options.testScriptTimeoutSeconds() < 1) {
            problems.add("A TestScript's time limit is at least 1 second; leave it out for no limit");
        }
        return problems;
    }

    // ---- suites and servers

    private Optional<IgEntry> entry(String id) {
        return igEntries.list().stream().filter(e -> e.id().equals(id)).findFirst();
    }

    /** One comment per IG source of the suite: what the entry asked for, when it is not what the run uses. */
    private List<String> igNotes(SuiteView view, SuiteUse use) {
        List<String> notes = new ArrayList<>();
        for (UsedIg ig : use.igs()) {
            String asked = entry(ig.entryId()).map(IgEntry::source).flatMap(s -> s.text()).orElse(null);
            String note = "IG entry '" + ig.entryId() + "'" + (asked == null ? "" : ", asked as " + asked);
            if (asked != null && ig.packageName() != null && !asked.equals(ig.source())) {
                note += ", resolved to " + ig.source() + (asked.endsWith("#current") || asked.endsWith("#dev")
                        ? " (a moving reference: the package cache holds the build this run used)" : "");
            }
            notes.add(note);
        }
        return notes;
    }

    /** A suite of the request that was found, with the server it runs against and the servers of its destinations. */
    private record Chosen(String name, SuiteUse use, @Nullable FhirVersion pinned, @Nullable ServerProfile server,
                          Map<Integer, ServerProfile> mapped) {
    }

    private SuiteConfig suite(String name, SuiteUse use, @Nullable FhirVersion pinned, @Nullable FhirServerConfig own,
                              Map<Integer, FhirServerConfig> destinations) {
        return new SuiteConfig(name, pinned == null ? SuiteConfig.AUTO : pinned.name(), use.folders().root(), null, null,
                null, use.igSources(), null, own, null, null, destinations);
    }

    /**
     * The servers of the suite's destinations (ADR-0019): profiles that exist. In check mode nothing is sent, so nothing is
     * mapped, as a suite's own server is not either.
     */
    private Map<Integer, ServerProfile> mapped(String suite, SuiteView view, boolean check, List<String> problems,
                                               List<String> warnings, @Nullable FhirVersion pinned) {
        Map<Integer, ServerProfile> mapped = new LinkedHashMap<>();
        if (check) {
            return mapped;
        }
        view.fhirServers().forEach((index, id) -> {
            ServerProfile profile = find(id);
            if (profile == null) {
                problems.add("The server '" + id + "' of destination " + index + " of the suite '" + suite
                        + "' does not exist");
                return;
            }
            mapped.put(index, profile);
            if (profile.fhirVersion() != null && pinned != null && !profile.fhirVersion().equalsIgnoreCase(pinned.name())) {
                warnings.add("The server '" + profile.id() + "' of destination " + index + " is FHIR " + profile.fhirVersion()
                        + ", the suite '" + suite + "' is FHIR " + pinned.name());
            }
        });
        return mapped;
    }

    private static Map<Integer, FhirServerConfig> servers(Map<Integer, ServerProfile> mapped,
                                                          Function<String, String> lookup, Set<String> missing) {
        Map<Integer, FhirServerConfig> servers = new LinkedHashMap<>();
        mapped.forEach((index, profile) -> servers.put(index, server(profile, lookup, missing)));
        return servers;
    }

    private ServerProfile find(String id) {
        return servers.list().stream().filter(s -> s.id().equals(id)).findFirst().orElse(null);
    }

    /** The profile as a run uses it: references resolved by {@code lookup}; what it does not have is added to {@code missing}. */
    private static FhirServerConfig server(ServerProfile profile, Function<String, String> lookup, Set<String> missing) {
        Map<String, String> headers = new LinkedHashMap<>();
        profile.headers().forEach((name, value) -> headers.put(name, References.resolve(value, lookup, missing)));
        OAuth2Profile auth = profile.oauth2();
        OAuth2Config oauth2 = auth == null ? null : new OAuth2Config(URI.create(auth.tokenUrl()),
                References.resolve(auth.clientId(), lookup, missing), References.resolve(auth.clientSecret(), lookup, missing),
                auth.scope(), OAuth2Config.ClientAuthentication.valueOf(auth.clientAuthentication()));
        return new FhirServerConfig(URI.create(profile.baseUrl()), headers, oauth2);
    }

    // ---- the rest of the configuration

    private RunConfiguration configuration(@Nullable FhirServerConfig server, List<SuiteConfig> suiteConfigs,
                                           RunOptions options, StartRun request, ValidationConfig validation) {
        ExecutionConfig execution = new ExecutionConfig(options.parallelism(), null,
                options.timeoutSeconds() == null ? null : Duration.ofSeconds(options.timeoutSeconds()),
                options.testScriptTimeoutSeconds() == null ? null : Duration.ofSeconds(options.testScriptTimeoutSeconds()),
                options.failFast());
        ReportingConfig reporting = new ReportingConfig(runsFolder(), FORMATS, true, true, null, config.redactHeaders());
        return new RunConfiguration(server, suiteConfigs, config.http(), execution, validation, reporting,
                config.packages(), new SelectConfig(request.testScripts(), request.tests()));
    }

    /**
     * @param config the validation settings as the run documents them
     * @param notes  what the one configuration cannot say, for the head of the effective configuration
     */
    private record ValidationSetup(ValidationConfig config, List<String> notes) {
    }

    /**
     * The validation of the run: the workbench's validators, routed per request ({@link Validators#forRun}). The configuration of the
     * run describes them as far as one configuration can – the managed validator, else the first attached one – and a note says
     * what else there is, so the effective configuration is honest about it.
     */
    private ValidationSetup validation(RunOptions options, List<String> warnings) {
        boolean available = validators.forRun().isEnabled();
        boolean validateTestScripts = options.validateTestScripts() != null ? options.validateTestScripts() : available;
        List<String> notes = new ArrayList<>();
        List<ValidatorView> all = validators.list();
        List<ValidatorView> attached = all.stream().filter(v -> !v.builtIn()).toList();
        boolean managed = all.stream().anyMatch(ValidatorView::builtIn);
        ValidationConfig base = config.validation();
        ValidationConfig described;
        if (!available) {
            described = ValidationConfig.disabled();
            warnings.add("No validator is available (none is attached, and workbench.validation.validator-jar is not set): an"
                    + " assertion with validateProfileId is reported as not validated, never as a pass");
            notes.add("No validator was available: validateProfileId was not checked.");
            return new ValidationSetup(described, notes);
        }
        if (managed) {
            described = new ValidationConfig(true, base.mode(),
                    base.validatorJar() == null ? null : base.validatorJar().toAbsolutePath(), base.javaExecutable(),
                    base.jvmArguments(), base.terminologyServer(), base.locale(), base.timeout(), validateTestScripts,
                    base.extraArguments(), base.server(), null);
            if (!attached.isEmpty()) {
                notes.add("The workbench also routed to attached validators: " + describe(attached));
            }
        } else {
            ValidatorView first = attached.getFirst();
            described = new ValidationConfig(true, ValidatorMode.ATTACH, null, null, null, base.terminologyServer(),
                    base.locale(), base.timeout(), validateTestScripts, null, null,
                    new AttachConfig(URI.create(first.url()), first.fhirVersion(), first.igs(), first.allowRemote()));
            if (attached.size() > 1) {
                notes.add("The workbench routed to several attached validators; this file names the first. All: "
                        + describe(attached));
            }
        }
        if (!validateTestScripts) {
            notes.add("The TestScripts themselves were not validated (validate-test-scripts: false).");
        }
        return new ValidationSetup(described, notes);
    }

    private static List<String> describe(List<ValidatorView> attached) {
        return attached.stream().map(v -> v.id() + " (FHIR " + v.fhirVersion() + ", " + v.url() + ")").toList();
    }
}
