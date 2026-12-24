package at.hl7.testing.runner.workbench;

import at.hl7.testing.runner.core.config.HttpConfig;
import at.hl7.testing.runner.core.engine.RunListener;
import at.hl7.testing.runner.core.http.HttpTransport;
import at.hl7.testing.runner.core.http.JdkHttpTransport;
import at.hl7.testing.runner.core.model.FhirVersion;
import at.hl7.testing.runner.core.spi.FhirVersionRegistry;
import at.hl7.testing.runner.workbench.author.Fixtures;
import at.hl7.testing.runner.workbench.author.ProfileCoverage;
import at.hl7.testing.runner.workbench.author.SuiteFiles;
import at.hl7.testing.runner.workbench.author.TestScriptChecker;
import at.hl7.testing.runner.workbench.author.TestScriptStructure;
import at.hl7.testing.runner.workbench.author.TestScripts;
import at.hl7.testing.runner.workbench.common.References;
import at.hl7.testing.runner.workbench.explore.ExchangeValidator;
import at.hl7.testing.runner.workbench.explore.Explorer;
import at.hl7.testing.runner.workbench.generate.CapabilityGenerator;
import at.hl7.testing.runner.workbench.generate.Drafts;
import at.hl7.testing.runner.workbench.generate.ExchangeGenerator;
import at.hl7.testing.runner.workbench.generate.Generations;
import at.hl7.testing.runner.workbench.generate.Generators;
import at.hl7.testing.runner.workbench.generate.Suggestions;
import at.hl7.testing.runner.workbench.generator.Generator;
import at.hl7.testing.runner.workbench.ig.IgEntries;
import at.hl7.testing.runner.workbench.run.Runs;
import at.hl7.testing.runner.workbench.server.ServerConnection;
import at.hl7.testing.runner.workbench.server.ServerProfiles;
import at.hl7.testing.runner.workbench.suite.Suites;
import at.hl7.testing.runner.workbench.validate.ValidatorBackends;
import at.hl7.testing.runner.workbench.validate.Validators;
import at.hl7.testing.runner.workbench.workspace.ServerProfile;
import at.hl7.testing.runner.workbench.workspace.WorkbenchStore;
import at.hl7.testing.runner.workbench.workspace.Workspace;
import jakarta.annotation.Nonnull;
import jakarta.annotation.Nullable;

import java.nio.file.Path;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.ServiceLoader;
import java.util.function.Function;

/**
 * The services of the workbench, wired (ADR-0029): servers, IG entries, suites and the explorer (P1), validators, the
 * TestScripts and fixtures of a suite, generators, generations and drafts (P2), runs (P3), on one workspace. No Spring and no
 * HTTP server: a front end calls these, and so could a CLI or an IDE plugin. The services have no static state
 * ({@code ADR-0004}); this object owns what has to be closed – the HTTP client, the evaluation pool, the validators it
 * started, the generations and the run that run.
 */
public final class Workbench implements AutoCloseable {

    private static final DateTimeFormatter SESSION = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");

    private final Workspace workspace;
    private final FhirVersionRegistry versions;
    private final ServerProfiles servers;
    private final IgEntries igs;
    private final Suites suites;
    private final Explorer explorer;
    private final Validators validators;
    private final TestScripts testScripts;
    private final TestScriptStructure structure;
    private final Fixtures fixtures;
    private final Generators generators;
    private final Generations generations;
    private final Drafts drafts;
    private final Suggestions suggestions;
    private final ExchangeValidator exchangeValidator;
    private final Runs runs;
    private final List<String> redactHeaders;
    private final AutoCloseable transport;

    private Workbench(Workspace workspace, FhirVersionRegistry versions, ServerProfiles servers, IgEntries igs,
                      Suites suites, Explorer explorer, Validators validators, TestScripts testScripts,
                      TestScriptStructure structure, Fixtures fixtures,
                      Generators generators, Generations generations, Drafts drafts, Suggestions suggestions,
                      ExchangeValidator exchangeValidator, Runs runs, List<String> redactHeaders,
                      AutoCloseable transport) {
        this.workspace = workspace;
        this.versions = versions;
        this.servers = servers;
        this.igs = igs;
        this.suites = suites;
        this.explorer = explorer;
        this.validators = validators;
        this.testScripts = testScripts;
        this.structure = structure;
        this.fixtures = fixtures;
        this.generators = generators;
        this.generations = generations;
        this.drafts = drafts;
        this.suggestions = suggestions;
        this.exchangeValidator = exchangeValidator;
        this.runs = runs;
        this.redactHeaders = redactHeaders;
        this.transport = transport;
    }

    /**
     * A workbench that sends with the JDK's HTTP client, finds the FHIR versions and the adapters of generators with
     * {@code ServiceLoader}, and validates with the managed validator of the settings and the attached ones of the workspace.
     */
    @Nonnull
    public static Workbench create(@Nonnull WorkbenchConfig config) {
        // requests of the explorer are shown as they are answered: a redirect is the user's step (ADR-0031)
        JdkHttpTransport transport = new JdkHttpTransport(new HttpConfig(config.http().connectTimeout(),
                config.http().requestTimeout(), false));
        return create(config, transport, FhirVersionRegistry.fromServiceLoader(), Clock.systemDefaultZone(),
                System::getenv, transport);
    }

    /**
     * A workbench with the parts given, for tests and for an application that has its own.
     *
     * @param transport   sends the requests of the explorer; it must not follow redirects
     * @param environment gives the value of an environment variable that a server profile refers to
     * @param closeable   closed with the workbench, e.g. the transport; may be {@code null}
     */
    @Nonnull
    public static Workbench create(@Nonnull WorkbenchConfig config, @Nonnull HttpTransport transport,
                                   @Nonnull FhirVersionRegistry versions, @Nonnull Clock clock,
                                   @Nonnull Function<String, String> environment, @Nullable AutoCloseable closeable) {
        return create(config, transport, versions, clock, environment, closeable, List.of());
    }

    /**
     * As above, with listeners that are told about every run besides the workbench's own – the application's, e.g. the one that
     * writes {@code testrunner.log} into the run's folder (P3).
     */
    @Nonnull
    public static Workbench create(@Nonnull WorkbenchConfig config, @Nonnull HttpTransport transport,
                                   @Nonnull FhirVersionRegistry versions, @Nonnull Clock clock,
                                   @Nonnull Function<String, String> environment, @Nullable AutoCloseable closeable,
                                   @Nonnull List<RunListener> runListeners) {
        List<Generator> adapters = new ArrayList<>();
        ServiceLoader.load(Generator.class).forEach(adapters::add);
        return create(config, transport, versions, clock, environment, closeable,
                ValidatorBackends.of(config.validation()), adapters, runListeners, JdkHttpTransport::new);
    }

    /**
     * A workbench with the validators and the adapters of generators given as well.
     *
     * @param backends where the validators come from
     * @param adapters the generators besides the workbench's own
     */
    @Nonnull
    public static Workbench create(@Nonnull WorkbenchConfig config, @Nonnull HttpTransport transport,
                                   @Nonnull FhirVersionRegistry versions, @Nonnull Clock clock,
                                   @Nonnull Function<String, String> environment, @Nullable AutoCloseable closeable,
                                   @Nonnull ValidatorBackends backends, @Nonnull List<Generator> adapters) {
        return create(config, transport, versions, clock, environment, closeable, backends, adapters, List.of(),
                JdkHttpTransport::new);
    }

    /**
     * A workbench with, besides what the others take, what a run is given (P3).
     *
     * @param runListeners told about every run besides the workbench's own, e.g. the listener that writes {@code testrunner.log}
     * @param runTransports sends the requests of a run, given the HTTP settings of its configuration, which follow redirects as
     *                      the command line does; closed after the run if it is {@link AutoCloseable}
     */
    @Nonnull
    public static Workbench create(@Nonnull WorkbenchConfig config, @Nonnull HttpTransport transport,
                                   @Nonnull FhirVersionRegistry versions, @Nonnull Clock clock,
                                   @Nonnull Function<String, String> environment, @Nullable AutoCloseable closeable,
                                   @Nonnull ValidatorBackends backends, @Nonnull List<Generator> adapters,
                                   @Nonnull List<RunListener> runListeners,
                                   @Nonnull Function<HttpConfig, HttpTransport> runTransports) {
        Workspace workspace = new Workspace(config.workspace());
        WorkbenchStore store = new WorkbenchStore(workspace);
        String session = "session_" + SESSION.format(LocalDateTime.now(clock.withZone(ZoneId.systemDefault())));
        Path sessionFolder = workspace.folder().resolve("explore").resolve(session);
        ServerConnection connection = new ServerConnection(transport, sessionFolder, config.redactHeaders(),
                environment, clock);
        IgEntries igs = new IgEntries(workspace, store, config.packages(), config.http());
        Suites suites = new Suites(workspace, store, igs, clock);
        ServerProfiles servers = new ServerProfiles(store, connection, suites, igs, clock);
        Explorer explorer = new Explorer(connection, servers, versions, config.evaluation());

        Validators validators = new Validators(store, suites, versions, backends);
        SuiteFiles files = new SuiteFiles(workspace);
        TestScriptChecker checker = new TestScriptChecker(versions, new ProfileCoverage(igs));
        TestScripts testScripts = new TestScripts(suites, files, checker, validators);
        TestScriptStructure structure = new TestScriptStructure(suites, versions);
        Fixtures fixtures = new Fixtures(suites, files, store, validators, checker, versions);
        Generators generators = new Generators(versions, config.generation(),
                List.of(new ExchangeGenerator(versions, clock), new CapabilityGenerator(versions, clock)), adapters);
        Drafts drafts = new Drafts(workspace, suites, files, checker, fixtures, validators, versions, clock);
        Generations generations = new Generations(generators, suites, files, explorer, drafts, versions,
                config.generation(), clock, () -> secrets(servers, environment));
        Runs runs = new Runs(workspace, suites, servers, igs, validators, versions, config, runListeners, runTransports,
                clock, environment);
        return new Workbench(workspace, versions, servers, igs, suites, explorer, validators, testScripts, structure, fixtures,
                generators, generations, drafts, new Suggestions(explorer), new ExchangeValidator(explorer, validators),
                runs, config.redactHeaders(), closeable);
    }

    /** The values of the credentials the server profiles refer to: what a generator's result must not contain. */
    private static List<String> secrets(ServerProfiles servers, Function<String, String> environment) {
        List<String> values = new ArrayList<>();
        for (ServerProfile profile : servers.list()) {
            List<String> references = new ArrayList<>(profile.headers().values().stream().filter(References::isCredential)
                    .toList());
            if (profile.oauth2() != null) {
                references.add(profile.oauth2().clientSecret());
            }
            references.forEach(reference -> References.names(reference).forEach(name -> {
                String value = environment.apply(name);
                if (value != null && !value.isEmpty()) {
                    values.add(value);
                }
            }));
        }
        return values;
    }

    @Nonnull
    public Workspace workspace() {
        return workspace;
    }

    /** The FHIR versions there is a module for, oldest first. */
    @Nonnull
    public List<FhirVersion> fhirVersions() {
        return versions.versions().stream().sorted().toList();
    }

    /** The headers whose values are masked and that a server profile may only set by a reference. */
    @Nonnull
    public List<String> redactHeaders() {
        return redactHeaders;
    }

    @Nonnull
    public ServerProfiles servers() {
        return servers;
    }

    @Nonnull
    public IgEntries igs() {
        return igs;
    }

    @Nonnull
    public Suites suites() {
        return suites;
    }

    @Nonnull
    public Explorer explorer() {
        return explorer;
    }

    @Nonnull
    public Validators validators() {
        return validators;
    }

    @Nonnull
    public TestScripts testScripts() {
        return testScripts;
    }

    /** The structured editor of a TestScript: its operations and assertions as parts, and edits by the path of an element (P4). */
    @Nonnull
    public TestScriptStructure testScriptStructure() {
        return structure;
    }

    @Nonnull
    public Fixtures fixtures() {
        return fixtures;
    }

    @Nonnull
    public Generators generators() {
        return generators;
    }

    @Nonnull
    public Generations generations() {
        return generations;
    }

    @Nonnull
    public Drafts drafts() {
        return drafts;
    }

    @Nonnull
    public Suggestions suggestions() {
        return suggestions;
    }

    @Nonnull
    public ExchangeValidator exchangeValidator() {
        return exchangeValidator;
    }

    @Nonnull
    public Runs runs() {
        return runs;
    }

    @Override
    public void close() {
        runs.close();
        generations.close();
        validators.close();
        explorer.close();
        if (transport != null) {
            try {
                transport.close();
            } catch (Exception e) {
                throw new IllegalStateException("Closing the workbench failed", e);
            }
        }
    }
}
