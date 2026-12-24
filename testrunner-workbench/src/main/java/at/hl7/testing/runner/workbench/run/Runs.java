package at.hl7.testing.runner.workbench.run;

import at.hl7.testing.runner.core.config.HttpConfig;
import at.hl7.testing.runner.core.config.RunConfiguration;
import at.hl7.testing.runner.core.config.SuiteConfig;
import at.hl7.testing.runner.core.engine.ConfigurationException;
import at.hl7.testing.runner.core.engine.RunControl;
import at.hl7.testing.runner.core.engine.RunInfo;
import at.hl7.testing.runner.core.engine.RunListener;
import at.hl7.testing.runner.core.engine.TestRunner;
import at.hl7.testing.runner.core.engine.TestRunners;
import at.hl7.testing.runner.core.http.HttpTransport;
import at.hl7.testing.runner.core.report.ActionFinished;
import at.hl7.testing.runner.core.report.RunExchanges;
import at.hl7.testing.runner.core.report.RunResult;
import at.hl7.testing.runner.core.report.TestScriptResult;
import at.hl7.testing.runner.core.report.TestScriptStarted;
import at.hl7.testing.runner.core.spi.FhirVersionRegistry;
import at.hl7.testing.runner.workbench.WorkbenchConfig;
import at.hl7.testing.runner.workbench.common.WorkbenchException;
import at.hl7.testing.runner.workbench.explore.RawExchange;
import at.hl7.testing.runner.workbench.ig.IgEntries;
import at.hl7.testing.runner.workbench.server.ServerProfiles;
import at.hl7.testing.runner.workbench.suite.Suites;
import at.hl7.testing.runner.workbench.validate.Validators;
import at.hl7.testing.runner.workbench.workspace.Workspace;
import jakarta.annotation.Nonnull;
import jakarta.annotation.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Running TestScripts from the workbench (ADR-0028 P3, ADR-0030): run, cancel, follow, look back.
 *
 * <ul>
 *   <li><b>One engine.</b> A run is {@link TestRunner#run} (or {@link TestRunner#check}) with a {@link RunConfiguration} built from the
 *       profiles of the workspace ({@link RunConfigurations}), the validators of the workbench ({@link Validators#forRun}) and a
 *       {@link RunListener} that turns what the engine reports into events. Nothing of the runner is reimplemented.</li>
 *   <li><b>One run at a time</b> (ADR-0030): the validators, the package cache and the report folders are shared. A second start is
 *       {@code run-active}. {@link #start} returns when the runner has started – so that the answer has the run's id, the folder
 *       name – or has refused the configuration, which is then a {@code validation} problem like every other.</li>
 *   <li><b>Cancel</b> is {@link RunControl#cancel}: checked between actions, nothing is killed, the teardown runs and the reports
 *       are written (ADR-0013).</li>
 *   <li><b>The folder is the record.</b> A run writes the runner's folder, {@code <workspace>/runs/run_<time>}, with
 *       {@code effective-config.yml} added; history is that folder, whoever made a run in it. Events are kept in memory for the
 *       runs of this session only.</li>
 *   <li><b>Secrets</b> given for one run live in the configuration of that run and nowhere else (ADR-0032).</li>
 * </ul>
 */
public final class Runs implements AutoCloseable {

    private static final Logger log = LoggerFactory.getLogger(Runs.class);

    /** How many ended runs keep their events in memory. */
    private static final int KEPT = 10;
    /** How long a start may take until the runner has started or refused: everything before it is checks of the configuration. */
    private static final Duration START_WAIT = Duration.ofSeconds(120);
    /** The most characters of a file of a run that is returned. */
    private static final int TEXT_LIMIT = 10_000_000;

    private final RunConfigurations configurations;
    private final RunFolders folders;
    private final FhirVersionRegistry versions;
    private final Validators validators;
    private final List<RunListener> listeners;
    private final Function<HttpConfig, HttpTransport> transports;
    private final Clock clock;
    private final Object lock = new Object();
    private final Map<String, Active> kept = new LinkedHashMap<>();
    private Active current;
    private final ExecutorService executor = Executors.newCachedThreadPool(task -> {
        Thread thread = new Thread(task, "workbench-run");
        thread.setDaemon(true);
        return thread;
    });
    // events are handed to the subscribers by one thread, in order, so that a slow client never holds a TestScript back
    private final ExecutorService dispatcher = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "workbench-run-events");
        thread.setDaemon(true);
        return thread;
    });

    /**
     * @param listeners  told about every run besides the workbench's own, e.g. the one that writes {@code testrunner.log}
     * @param transports sends the requests of a run, given the HTTP settings of its configuration; closed after the run if it is
     *                   {@link AutoCloseable}
     * @param environment gives the value of an environment variable that a server profile refers to
     */
    public Runs(@Nonnull Workspace workspace, @Nonnull Suites suites, @Nonnull ServerProfiles servers,
                @Nonnull IgEntries igs, @Nonnull Validators validators, @Nonnull FhirVersionRegistry versions,
                @Nonnull WorkbenchConfig config, @Nonnull List<RunListener> listeners,
                @Nonnull Function<HttpConfig, HttpTransport> transports, @Nonnull Clock clock,
                @Nonnull Function<String, String> environment) {
        this.configurations = new RunConfigurations(workspace, suites, servers, igs, validators, versions, config,
                environment);
        this.folders = new RunFolders(configurations.runsFolder());
        this.versions = versions;
        this.validators = validators;
        this.listeners = List.copyOf(listeners);
        this.transports = transports;
        this.clock = clock;
    }

    // ---- before a run

    /**
     * What a run of the request would do, said before anything starts: the problems that would keep it from starting, the
     * environment variables that are not set, the TestScripts it would run and the configuration it would write. Sends nothing,
     * writes nothing, starts nothing – but it resolves the suites' IGs, as a run does.
     */
    @Nonnull
    public RunPreview preview(@Nonnull StartRun request) {
        Planned planned = plan(request);
        return new RunPreview(planned.problems().isEmpty(), request.mode(), planned.problems(), planned.warnings(),
                planned.plan().missing(), planned.plan().suites(), planned.listed(), planned.plan().effectiveConfig());
    }

    private record Planned(RunConfigurations.Plan plan, List<String> problems, List<String> warnings,
                           List<ListedTestScript> listed) {
    }

    private Planned plan(StartRun request) {
        RunConfigurations.Plan plan = configurations.plan(request);
        List<String> problems = new ArrayList<>(plan.problems());
        List<ListedTestScript> listed = List.of();
        if (plan.configuration() != null) {
            try {
                listed = runner(noTransport(), List.of()).list(plan.configuration()).stream()
                        .map(l -> new ListedTestScript(l.index(), l.suite(), RunViews.file(l.file()),
                                l.fhirVersion() == null ? null : l.fhirVersion().name(), l.name(), l.url(), l.tests(),
                                l.testCount(), l.problem(), l.destinations())).toList();
                if (listed.isEmpty()) {
                    problems.add(request.testScripts().isEmpty() && request.tests().isEmpty()
                            ? "The suites hold no TestScript to run"
                            : "The selection matches no TestScript" + (request.tests().isEmpty() ? "" : " with a test of that name"));
                }
            } catch (ConfigurationException e) {
                problems.addAll(e.problems());
            }
        }
        List<String> warnings = new ArrayList<>(plan.warnings());
        if (!plan.check()) {
            warnings.addAll(unmappedDestinations(listed, plan.suites()));
        }
        return new Planned(plan, List.copyOf(problems), List.copyOf(warnings), listed);
    }

    /**
     * What a run would report as a {@code Load} error and the person can still fix: a TestScript that addresses several servers
     * (ADR-0019) whose suite does not map each of its destinations. A warning, not a problem – the other TestScripts run, and
     * the selection may leave this one out.
     */
    private static List<String> unmappedDestinations(List<ListedTestScript> listed, List<PlannedSuite> suites) {
        List<String> warnings = new ArrayList<>();
        for (ListedTestScript testScript : listed) {
            if (testScript.destinations().size() < 2) {
                continue;
            }
            List<Integer> mapped = suites.stream().filter(s -> s.name().equals(testScript.suite())).findFirst()
                    .map(s -> s.destinations().stream().map(PlannedDestination::index).toList()).orElse(List.of());
            List<Integer> unmapped = testScript.destinations().stream().filter(d -> !mapped.contains(d)).toList();
            if (!unmapped.isEmpty()) {
                warnings.add("The TestScript " + testScript.file() + " of the suite '" + testScript.suite() + "' addresses "
                        + testScript.destinations().size() + " servers (destinations " + testScript.destinations() + "), but"
                        + " destination" + (unmapped.size() > 1 ? "s " : " ") + unmapped + (unmapped.size() > 1 ? " are" : " is")
                        + " not mapped to a server: the run reports it as an error and sends nothing. Map "
                        + (unmapped.size() > 1 ? "them" : "it") + " in the suite");
            }
        }
        return warnings;
    }

    /** What a listing is given as transport: it sends nothing. */
    private static HttpTransport noTransport() {
        return request -> {
            throw new IllegalStateException("A listing sends nothing");
        };
    }

    private TestRunner runner(HttpTransport transport, List<RunListener> own) {
        List<RunListener> all = new ArrayList<>(own);
        all.addAll(listeners);
        return new TestRunner(versions, transport, validators.forRun(), TestRunners.defaultReportWriters(versions), all,
                clock);
    }

    // ---- start, cancel

    /**
     * Starts a run; the answer is the run, running, with its id – the name of its folder.
     *
     * @throws WorkbenchException {@code validation} for what keeps it from starting – the problems of {@link #preview}, or what
     *                            the runner refuses –, {@code run-active} while another runs, {@code not-found} for nothing here
     */
    @Nonnull
    public RunView start(@Nonnull StartRun request) {
        Planned planned = plan(request);
        if (!planned.problems().isEmpty()) {
            throw WorkbenchException.invalid(planned.problems());
        }
        RunConfiguration configuration = planned.plan().configuration();
        Active run = new Active(request.mode(), planned.plan().effectiveConfig(), planned.listed(),
                planned.plan().suites().stream().map(PlannedSuite::name).toList(), servers(configuration));
        synchronized (lock) {
            if (current != null && current.isActive()) {
                throw WorkbenchException.of(WorkbenchException.Kind.RUN_ACTIVE, "A run is running (" + current.id
                        + "); one at a time. Cancel it, or wait for it to end");
            }
            current = run;
        }
        executor.execute(() -> execute(run, configuration));
        try {
            run.started.get(START_WAIT.toSeconds(), TimeUnit.SECONDS);
        } catch (ExecutionException e) {
            release(run);
            if (e.getCause() instanceof ConfigurationException refused) {
                throw WorkbenchException.invalid(refused.problems());
            }
            throw new IllegalStateException("The run could not start: " + e.getCause(), e.getCause());
        } catch (TimeoutException e) {
            run.control.cancel("the run did not start in time");
            release(run);
            throw WorkbenchException.of(WorkbenchException.Kind.CONFLICT, "The run did not start within "
                    + START_WAIT.toSeconds() + " s and was cancelled");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            run.control.cancel("the workbench stopped");
            release(run);
            throw new IllegalStateException("Interrupted while the run started", e);
        }
        return run.view();
    }

    /** The base URLs of the servers the run's suites run against. */
    private static List<String> servers(RunConfiguration configuration) {
        List<String> servers = new ArrayList<>();
        for (SuiteConfig suite : configuration.suites()) {
            configuration.fhirServerOf(suite).base().filter(b -> !servers.contains(b)).ifPresent(servers::add);
            suite.fhirServers().values().forEach(mapped -> mapped.base().filter(b -> !servers.contains(b))
                    .ifPresent(servers::add));
        }
        return servers;
    }

    private void release(Active run) {
        synchronized (lock) {
            if (current == run) {
                current = null;
            }
        }
    }

    /**
     * Cancels a running run: no further TestScript starts, the running ones stop before their next action, their teardown runs and
     * the reports are written (ADR-0013). Cancelling one that has ended changes nothing.
     *
     * @throws WorkbenchException {@code not-found}
     */
    @Nonnull
    public RunView cancel(@Nonnull String id) {
        Active run = inMemory(id);
        if (run == null) {
            return get(id);
        }
        run.cancel();
        return run.view();
    }

    // ---- look

    /** The run, running or ended. @throws WorkbenchException {@code not-found} */
    @Nonnull
    public RunView get(@Nonnull String id) {
        Active run = inMemory(id);
        if (run != null) {
            return run.view();
        }
        return fromFolder(id);
    }

    /** The runs of the workspace, newest first: the folders of {@code runs/}, whoever made them; at most 200. */
    @Nonnull
    public List<RunSummary> list() {
        List<RunSummary> summaries = new ArrayList<>();
        for (String id : folders.ids()) {
            try {
                summaries.add(RunViews.summary(get(id)));
            } catch (WorkbenchException e) {
                // removed while listing
            }
        }
        return summaries;
    }

    /**
     * The bytes of an exchange of a run as the communication log wrote them, headers that carry credentials masked.
     *
     * @throws WorkbenchException {@code not-found} for a run or request id that does not exist
     */
    @Nonnull
    public RawExchange exchange(@Nonnull String id, @Nonnull String requestId) {
        RunExchanges.Exchange exchange = folders.exchanges(id).find(requestId)
                .orElseThrow(() -> WorkbenchException.notFound("exchange " + requestId + " in the run", id));
        return new RawExchange(requestId, exchange.request(), exchange.response(), exchange.error());
    }

    /** {@code report.html} of the run. @throws WorkbenchException {@code not-found} */
    @Nonnull
    public String report(@Nonnull String id) {
        return text(id, RunFolders.REPORT, "report");
    }

    /** {@code effective-config.yml} of the run: the configuration it ran with. @throws WorkbenchException {@code not-found} */
    @Nonnull
    public String effectiveConfig(@Nonnull String id) {
        return text(id, RunFolders.EFFECTIVE_CONFIG, "effective configuration");
    }

    /** {@code testrunner.log} of the run. @throws WorkbenchException {@code not-found} */
    @Nonnull
    public String log(@Nonnull String id) {
        return text(id, RunFolders.LOG, "log");
    }

    private String text(String id, String name, String what) {
        Path file = folders.file(id, name).orElseThrow(() -> WorkbenchException.notFound(what + " of the run", id));
        return RunFolders.readText(file, TEXT_LIMIT);
    }

    /**
     * Follows the events of a run of this session: those after {@code afterSequence}, then new ones until it ends.
     *
     * @param afterSequence the last event the client has, 0 for all
     * @return what ends the subscription; closing it stops the events
     * @throws WorkbenchException {@code not-found} for a run whose events are not kept: the folder is the record
     */
    @Nonnull
    public AutoCloseable subscribe(@Nonnull String id, long afterSequence, @Nonnull Consumer<RunEvent> listener) {
        Active run = inMemory(id);
        if (run == null) {
            folders.folder(id);
            throw WorkbenchException.notFound("event stream of the run (only the runs of this session keep their events; the"
                    + " folder is the record)", id);
        }
        return run.subscribe(afterSequence, listener);
    }

    private Active inMemory(String id) {
        synchronized (lock) {
            if (current != null && id.equals(current.id)) {
                return current;
            }
            return kept.get(id);
        }
    }

    private RunView fromFolder(String id) {
        Optional<RunResult> result = folders.result(id);
        boolean report = folders.file(id, RunFolders.REPORT).isPresent();
        boolean effective = folders.file(id, RunFolders.EFFECTIVE_CONFIG).isPresent();
        boolean logFile = folders.file(id, RunFolders.LOG).isPresent();
        String mode = RunFolders.mode(id);
        if (result.isEmpty()) {
            return new RunView(id, mode, RunSummary.INCOMPLETE, RunFolders.startedOf(id).toString(), null, null, null, null,
                    RunCounts.none(), List.of(), List.of(), List.of(), report, effective, logFile);
        }
        RunResult run = result.get();
        List<TestScriptView> testScripts = RunViews.testScripts(run);
        return new RunView(id, mode, RunSummary.FINISHED, run.started().toString(),
                run.started().plus(run.duration()).toString(), run.duration().toMillis(), RunViews.outcome(testScripts), null,
                RunViews.counts(testScripts), RunViews.suites(testScripts), RunViews.servers(testScripts), testScripts, report,
                effective, logFile);
    }

    // ---- the work

    private void execute(Active run, RunConfiguration configuration) {
        HttpTransport transport = transports.apply(configuration.http());
        try {
            TestRunner runner = runner(transport, List.of(run.listener));
            RunResult result = run.check ? runner.check(configuration, run.control) : runner.run(configuration, run.control);
            run.ended(result);
        } catch (ConfigurationException e) {
            run.refused(e);
        } catch (RuntimeException | Error e) {
            log.error("The run failed: {}", e.toString(), e);
            run.crashed(e);
        } finally {
            if (transport instanceof AutoCloseable closeable) {
                try {
                    closeable.close();
                } catch (Exception e) {
                    log.debug("Closing the transport of a run failed: {}", e.toString());
                }
            }
            synchronized (lock) {
                if (current == run) {
                    current = null;
                }
                if (run.id != null) {
                    kept.put(run.id, run);
                    List<Active> over = kept.values().stream().filter(a -> !a.isActive())
                            .sorted(Comparator.comparing(a -> a.startedAt)).toList();
                    over.stream().limit(Math.max(0, over.size() - KEPT)).forEach(old -> kept.remove(old.id));
                }
            }
        }
    }

    @Override
    public void close() {
        Active run;
        synchronized (lock) {
            run = current;
        }
        if (run != null) {
            run.control.cancel("the workbench stopped");
            try {
                run.control.awaitFinished(Duration.ofSeconds(30));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        executor.shutdownNow();
        dispatcher.shutdownNow();
    }

    // ---- one run

    private final class Active {

        final String mode;
        final boolean check;
        final String effectiveConfig;
        final List<String> suites;
        final List<String> servers;
        final RunControl control = new RunControl();
        final CompletableFuture<String> started = new CompletableFuture<>();
        final RunListener listener = new EventListener();
        final List<RunEvent> events = new ArrayList<>();
        final List<Subscription> subscriptions = new ArrayList<>();
        final List<TestScriptView> testScripts = new ArrayList<>();
        volatile String id;
        volatile Instant startedAt = Instant.EPOCH;
        private Instant endedAt;
        private Duration duration;
        private String state = RunSummary.RUNNING;
        private String error;

        Active(String mode, String effectiveConfig, List<ListedTestScript> listed, List<String> suites, List<String> servers) {
            this.mode = mode;
            this.check = StartRun.CHECK.equals(mode);
            this.effectiveConfig = effectiveConfig == null ? "" : effectiveConfig;
            this.suites = suites;
            this.servers = servers;
            for (ListedTestScript l : listed) {
                testScripts.add(new TestScriptView(l.index(), l.suite(), l.file(), l.name(), l.url(), l.fhirVersion(),
                        TestScriptView.WAITING, null, null, List.of(), List.of()));
            }
        }

        synchronized boolean isActive() {
            return state.equals(RunSummary.RUNNING) || state.equals(RunSummary.STOPPING);
        }

        synchronized void cancel() {
            if (state.equals(RunSummary.RUNNING)) {
                state = RunSummary.STOPPING;
                control.cancel("the run was cancelled in the workbench");
            }
        }

        synchronized RunView view() {
            List<TestScriptView> scripts = List.copyOf(testScripts);
            boolean over = !isActive();
            String name = id;
            boolean report = name != null && folders.file(name, RunFolders.REPORT).isPresent();
            boolean effective = name != null && folders.file(name, RunFolders.EFFECTIVE_CONFIG).isPresent();
            boolean logFile = name != null && folders.file(name, RunFolders.LOG).isPresent();
            return new RunView(name == null ? "" : name, mode, state, startedAt.toString(),
                    endedAt == null ? null : endedAt.toString(), duration == null ? null : duration.toMillis(),
                    over && error == null ? RunViews.outcome(scripts) : null, error, RunViews.counts(scripts), suites,
                    servers, scripts, report, effective, logFile);
        }

        // ---- the end

        void ended(RunResult result) {
            synchronized (this) {
                List<TestScriptView> finished = RunViews.testScripts(result);
                testScripts.clear();
                testScripts.addAll(finished);
                duration = result.duration();
                endedAt = clock.instant();
                boolean cancelled = state.equals(RunSummary.STOPPING);
                state = cancelled ? RunSummary.STOPPED : RunSummary.FINISHED;
                String outcome = RunViews.outcome(finished);
                emit(cancelled ? RunEvent.RUN_STOPPED : RunEvent.RUN_FINISHED, cancelled
                        ? "The run was cancelled: " + sentence(RunViews.counts(finished))
                        : "The run ended: " + sentence(RunViews.counts(finished)), null, null, null, null, null, null, null,
                        outcome, null, null);
            }
        }

        void refused(ConfigurationException e) {
            if (!started.isDone()) {
                started.completeExceptionally(e);
                return;
            }
            crashed(e);
        }

        void crashed(Throwable e) {
            if (!started.isDone()) {
                started.completeExceptionally(e);
                return;
            }
            synchronized (this) {
                error = "The runner failed: " + e + ". The reports were written as far as the run had come";
                endedAt = clock.instant();
                duration = Duration.between(startedAt, endedAt);
                state = RunSummary.FAILED;
                emit(RunEvent.RUN_FAILED, error, null, null, null, null, null, null, null, null, null, null);
            }
        }

        // ---- events

        /** Adds an event and wakes the dispatcher; call with the lock held. */
        private void emit(String type, String message, @Nullable Integer index, @Nullable String suite,
                          @Nullable String testScript, @Nullable String phase, @Nullable String phaseName,
                          @Nullable String kind, @Nullable String description, @Nullable String outcome,
                          @Nullable String requestId, @Nullable Boolean warning) {
            RunEvent event = new RunEvent(events.size() + 1L, type, id == null ? "" : id, clock.instant().toString(), message,
                    RunViews.counts(testScripts), index, suite, testScript, phase, phaseName, kind, description, outcome,
                    requestId, warning);
            events.add(event);
            try {
                dispatcher.execute(this::deliver);
            } catch (RejectedExecutionException e) {
                // the workbench is closing
            }
        }

        @Nonnull
        AutoCloseable subscribe(long afterSequence, Consumer<RunEvent> consumer) {
            Subscription subscription;
            synchronized (this) {
                int next = (int) Math.min(events.size(), Math.max(0, afterSequence));
                subscription = new Subscription(consumer, next);
                subscriptions.add(subscription);
            }
            try {
                dispatcher.execute(this::deliver);
            } catch (RejectedExecutionException e) {
                subscription.closed = true;
            }
            return () -> {
                synchronized (this) {
                    subscription.closed = true;
                    subscriptions.remove(subscription);
                }
            };
        }

        /** Hands every subscriber what it has not had, in order; runs on the dispatcher's thread only. */
        void deliver() {
            List<Subscription> current;
            synchronized (this) {
                current = List.copyOf(subscriptions);
            }
            for (Subscription subscription : current) {
                while (!subscription.closed) {
                    RunEvent next;
                    synchronized (this) {
                        if (subscription.next >= events.size()) {
                            break;
                        }
                        next = events.get(subscription.next++);
                    }
                    try {
                        subscription.consumer.accept(next);
                    } catch (RuntimeException e) {
                        subscription.closed = true;
                    }
                }
            }
        }

        private final class EventListener implements RunListener {

            @Override
            public void runStarted(@Nonnull RunInfo run) {
                synchronized (Active.this) {
                    id = run.runId();
                    startedAt = run.started();
                    writeEffectiveConfig(run.runDirectory());
                    emit(RunEvent.RUN_STARTED, (check ? "Checking " : "Running ") + testScripts.size() + " TestScript"
                            + (testScripts.size() == 1 ? "" : "s") + " of " + String.join(", ", suites), null, null, null,
                            null, null, null, null, null, null, null);
                }
                synchronized (lock) {
                    kept.put(run.runId(), Active.this);
                }
                started.complete(run.runId());
            }

            @Override
            public void testScriptStarted(@Nonnull RunInfo run, @Nonnull TestScriptStarted testScript) {
                synchronized (Active.this) {
                    String file = RunViews.file(testScript.source());
                    update(testScript.index(), existing -> new TestScriptView(existing.index(), existing.suite(), existing.file(),
                            existing.name(), existing.url(), existing.fhirVersion(), TestScriptView.RUNNING, null, null,
                            List.of(), List.of()), () -> new TestScriptView(testScript.index(), testScript.suite(), file, null,
                            null, null, TestScriptView.RUNNING, null, null, List.of(), List.of()));
                    emit(RunEvent.TESTSCRIPT_STARTED, "TestScript " + testScript.index() + " of " + testScript.total() + ": "
                            + file, testScript.index(), testScript.suite(), file, null, null, null, null, null, null, null);
                }
            }

            @Override
            public void actionFinished(@Nonnull RunInfo run, @Nonnull ActionFinished action) {
                synchronized (Active.this) {
                    TestScriptView script = testScripts.stream().filter(t -> t.index() == action.index()).findFirst()
                            .orElse(null);
                    emit(RunEvent.ACTION_FINISHED, action.action().description() + ": " + RunViews.outcome(action.action()
                            .outcome()), action.index(), script == null ? null : script.suite(), script == null ? null
                            : script.file(), action.phase().name().toLowerCase(Locale.ROOT), action.phaseName(),
                            action.action().kind(), action.action().description(), RunViews.outcome(action.action().outcome()),
                            action.action().requestId(), action.action().warning());
                }
            }

            @Override
            public void testScriptFinished(@Nonnull RunInfo run, @Nonnull TestScriptResult result) {
                synchronized (Active.this) {
                    TestScriptView view = RunViews.testScript(result);
                    update(result.index(), existing -> view, () -> view);
                    emit(RunEvent.TESTSCRIPT_FINISHED, (view.name() == null ? view.file() : view.name()) + ": "
                            + view.outcome(), view.index(), view.suite(), view.file(), null, null, null, null, view.outcome(),
                            null, null);
                }
            }

            private void update(int index, Function<TestScriptView, TestScriptView> change, Supplier<TestScriptView> add) {
                for (int i = 0; i < testScripts.size(); i++) {
                    if (testScripts.get(i).index() == index) {
                        testScripts.set(i, change.apply(testScripts.get(i)));
                        return;
                    }
                }
                testScripts.add(add.get());
                testScripts.sort(Comparator.comparingInt(TestScriptView::index));
            }

            private void writeEffectiveConfig(Path folder) {
                try {
                    Files.createDirectories(folder);
                    Files.writeString(folder.resolve(RunFolders.EFFECTIVE_CONFIG), effectiveConfig, StandardCharsets.UTF_8);
                } catch (IOException e) {
                    log.warn("The effective configuration of {} could not be written: {}", folder, e.toString());
                }
            }
        }
    }

    private static final class Subscription {

        final Consumer<RunEvent> consumer;
        int next;
        volatile boolean closed;

        Subscription(Consumer<RunEvent> consumer, int next) {
            this.consumer = consumer;
            this.next = next;
        }
    }

    private static String sentence(RunCounts counts) {
        return counts.finished() + " of " + counts.total() + " TestScripts ended (" + counts.pass() + " pass, " + counts.fail()
                + " fail, " + counts.error() + " error, " + counts.skip() + " skip)";
    }
}
