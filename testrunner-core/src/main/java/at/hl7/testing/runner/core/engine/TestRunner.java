package at.hl7.testing.runner.core.engine;

import at.hl7.testing.runner.core.config.RunConfiguration;
import at.hl7.testing.runner.core.config.SelectConfig;
import at.hl7.testing.runner.core.http.HttpTransport;
import at.hl7.testing.runner.core.model.FhirVersion;
import at.hl7.testing.runner.core.model.TestDefinition;
import at.hl7.testing.runner.core.model.TestScript;
import at.hl7.testing.runner.core.report.ReportWriter;
import at.hl7.testing.runner.core.report.RunResult;
import at.hl7.testing.runner.core.report.TestScriptResult;
import at.hl7.testing.runner.core.ig.PackageException;
import at.hl7.testing.runner.core.source.PackageSuites;
import at.hl7.testing.runner.core.source.TestScriptDiscovery;
import at.hl7.testing.runner.core.source.TestScriptLoader;
import at.hl7.testing.runner.core.source.TestScriptSource;
import at.hl7.testing.runner.core.spi.FhirVersionRegistry;
import at.hl7.testing.runner.core.spi.ProfileValidator;
import at.hl7.testing.runner.core.spi.TestScriptFormatException;
import jakarta.annotation.Nonnull;
import jakarta.annotation.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;

/**
 * Runs the TestScripts of a {@link RunConfiguration} and writes the reports. The entry point of the engine.
 *
 * <p>{@link #check} does everything a run does before it sends anything – discovery, loading, the checks before
 * sending, the validation of the TestScripts – and reports that, without a FHIR server. {@link #list} only says what
 * a run would run.
 *
 * <p>{@code RunConfiguration.select} narrows a run, a check and a list to some TestScripts and tests; see
 * {@link #list}.
 *
 * <p>Stateless between runs and thread-safe: everything about a run lives in its {@link RunContext}. The
 * collaborators are passed in, so the runner works without any framework; the Spring Boot auto-configuration
 * merely wires them.
 */
public final class TestRunner {

    /** MDC key holding {@code <NN>_<TestScript>} while a TestScript runs, to tell parallel log lines apart. */
    public static final String MDC_TEST_SCRIPT = "testScript";

    private static final Logger log = LoggerFactory.getLogger(TestRunner.class);

    private final FhirVersionRegistry versions;
    private final ProfileValidator validator;
    private final RunListeners listeners;
    private final Clock clock;
    private final Function<RunConfiguration, PackageSuites> packages;
    private final RunScheduler scheduler = new RunScheduler();
    private final TestScriptRunner testScripts;
    private final TestScriptResults results;
    private final ReportPublisher reports;

    public TestRunner(@Nonnull FhirVersionRegistry versions, @Nonnull HttpTransport transport,
                      @Nonnull ProfileValidator validator, @Nonnull List<ReportWriter> reportWriters,
                      @Nonnull List<RunListener> listeners, @Nonnull Clock clock) {
        this(versions, transport, validator, reportWriters, listeners, clock,
                c -> new PackageSuites(c.packages(), c.http()));
    }

    /**
     * @param packages resolves the suites read from FHIR packages, given the configuration of the run; closed after
     *                 the resolution
     */
    public TestRunner(@Nonnull FhirVersionRegistry versions, @Nonnull HttpTransport transport,
                      @Nonnull ProfileValidator validator, @Nonnull List<ReportWriter> reportWriters,
                      @Nonnull List<RunListener> listeners, @Nonnull Clock clock,
                      @Nonnull Function<RunConfiguration, PackageSuites> packages) {
        this.versions = versions;
        this.validator = validator;
        this.listeners = new RunListeners(listeners);
        this.clock = clock;
        this.packages = packages;
        this.results = new TestScriptResults(clock);
        this.testScripts = new TestScriptRunner(versions, validator, new ExecutionFactory(transport, validator, clock),
                results, this.listeners, clock);
        this.reports = new ReportPublisher(reportWriters);
    }

    /**
     * Runs the configured TestScripts.
     *
     * @throws ConfigurationException if the configuration cannot be used, e.g. a package of a suite cannot be found;
     *                                nothing is run then
     */
    @Nonnull
    public RunResult run(@Nonnull RunConfiguration configuration) {
        return run(configuration, new RunControl());
    }

    /**
     * Runs the configured TestScripts under a {@link RunControl}, through which the run can be stopped from another
     * thread, e.g. by a shutdown hook.
     *
     * <p>Once the run has started, the reports are always written, whatever happens: after a normal end, a stop, an
     * unexpected exception (which is then rethrown) or {@link RunControl#reportNow()}. A TestScript that did not end is
     * {@code error}, one that did not start {@code skip}, both with the reason.
     *
     * @param control controls this run only; a new one is needed for every run
     * @throws ConfigurationException if the configuration cannot be used; nothing is run then
     */
    @Nonnull
    public RunResult run(@Nonnull RunConfiguration configuration, @Nonnull RunControl control) {
        try {
            return start(configuration, control, RunMode.RUN);
        } finally {
            control.finish();
        }
    }

    /**
     * Checks the configured TestScripts without sending anything: discovers and loads them, applies the checks that
     * run before anything is sent and, if {@code validation.validate-test-scripts} is on, validates each TestScript.
     * Needs no FHIR server.
     *
     * <p>Every TestScript gets one phase, {@code Load}: {@code pass} with the warnings, or {@code error} with every
     * problem, as in a run. The reports are written as for a run, into a folder {@code check_<timestamp>}, except the
     * FHIR TestReports: nothing was tested.
     *
     * @throws ConfigurationException if the configuration cannot be used; nothing is checked then
     */
    @Nonnull
    public RunResult check(@Nonnull RunConfiguration configuration) {
        return check(configuration, new RunControl());
    }

    /**
     * {@link #check(RunConfiguration)} under a {@link RunControl}. The run timeout applies; the TestScript timeout and
     * fail-fast do not, since every TestScript is checked.
     *
     * @param control controls this check only; a new one is needed for every call
     */
    @Nonnull
    public RunResult check(@Nonnull RunConfiguration configuration, @Nonnull RunControl control) {
        try {
            return start(configuration, control, RunMode.CHECK);
        } finally {
            control.finish();
        }
    }

    /**
     * What a run of this configuration would run, in the order it would run it: the TestScripts the suites hold and
     * {@code select} selects, with the tests selected of each. Reads the TestScripts, sends nothing, writes nothing.
     *
     * <p>A TestScript is selected when a pattern of {@code select.test-scripts} matches its file name, name or url, and,
     * if {@code select.tests} is given, at least one of its tests. A file that cannot be read is listed with an empty
     * list of tests and its problem; with {@code select.tests} it is listed only if a TestScript pattern names its file.
     *
     * @throws ConfigurationException if the configuration cannot be used
     */
    @Nonnull
    public List<Listed> list(@Nonnull RunConfiguration configuration) {
        RunConfiguration resolved = resolve(configuration, false);
        Selection selection = new Selection(resolved.select());
        List<Listed> listed = new ArrayList<>();
        TestScriptLoader loader = new TestScriptLoader(versions);
        for (TestScriptSource source : TestScriptDiscovery.discover(resolved.suites())) {
            TestScript testScript = null;
            String problem = null;
            try {
                testScript = loader.map(source);
            } catch (TestScriptFormatException e) {
                problem = e.getMessage();
            } catch (RuntimeException e) {
                problem = "Unexpected error: " + e;
            }
            if (selection.selects(source, testScript)) {
                listed.add(new Listed(listed.size() + 1, source.suite().name(), source.file(),
                        testScript == null ? null : testScript.fhirVersion(),
                        testScript == null ? null : testScript.displayName(),
                        testScript == null ? null : testScript.url(),
                        testScript == null ? List.of() : selection.tests(testScript).stream().map(TestDefinition::name)
                                .toList(),
                        testScript == null ? 0 : testScript.tests().size(), problem,
                        testScript == null ? List.of() : List.copyOf(testScript.destinationIndexes())));
            }
        }
        return listed;
    }

    /**
     * A TestScript a run would run, see {@link #list}.
     *
     * @param index       its position in the run, starting at 1
     * @param suite       the name of its suite
     * @param file        the file
     * @param fhirVersion its FHIR version, {@code null} if it cannot be read
     * @param name        its name for reports ({@code TestScript.name}, title or id), {@code null} if it cannot be read
     * @param url         {@code TestScript.url}, may be {@code null}
     * @param tests       the names of the tests that would run
     * @param testCount   how many tests the TestScript has, selected or not
     * @param problem     why the file cannot be read, {@code null} if it can; the run reports it as {@code error}
     * @param destinations the {@code TestScript.destination} indexes it names, in order (ADR-0019); more than one means it
     *                    addresses several servers, which {@code suites[n].fhir-servers} must map; empty if it names none
     *                    or cannot be read
     */
    public record Listed(int index, @Nonnull String suite, @Nonnull Path file, @Nullable FhirVersion fhirVersion,
                         @Nullable String name, @Nullable String url, @Nonnull List<String> tests, int testCount,
                         @Nullable String problem, @Nonnull List<Integer> destinations) {

        public Listed {
            tests = List.copyOf(tests);
            destinations = List.copyOf(destinations);
        }
    }

    /**
     * Checks the configuration and resolves its package suites.
     *
     * @param validates whether the run uses the validator, whose configuration problems then count, and which then
     *                  needs the packages a suite's package depends on
     * @throws ConfigurationException if the configuration cannot be used
     */
    private RunConfiguration resolve(RunConfiguration configuration, boolean validates) {
        List<String> problems = new ArrayList<>(configuration.problems());
        problems.addAll(configuration.unsupportedVersions(versions.versions()));
        problems.addAll(configuration.unknownFormats(reports.formats()));
        if (validates) {
            problems.addAll(validator.configurationProblems());
        }
        if (problems.isEmpty()) {
            // the packages a package depends on matter only to the validator; it gets them from the cache, verified
            boolean dependencies = validates && validator.isEnabled();
            try (PackageSuites resolver = packages.apply(configuration)) {
                configuration = configuration.withSuites(resolver.resolve(configuration.suites(), dependencies));
                problems.addAll(configuration.unsupportedVersions(versions.versions())); // versions of the packages
            } catch (PackageException e) {
                problems.add(e.getMessage());
            }
        }
        if (!problems.isEmpty()) {
            throw new ConfigurationException(problems);
        }
        return configuration;
    }

    private RunResult start(RunConfiguration configuration, RunControl control, RunMode mode) {
        configuration = resolve(configuration, mode == RunMode.RUN || configuration.validation().validateTestScripts());
        RunContext run = RunContext.start(configuration, clock.instant(), mode == RunMode.CHECK ? "check" : "run");
        try {
            Files.createDirectories(run.runDirectory());
        } catch (IOException e) {
            throw new ConfigurationException(List.of("Cannot create the result folder " + run.runDirectory() + ": " + e));
        }
        RunProgress progress = new RunProgress();
        Duration timeout = configuration.execution().timeout();
        control.begin(clock, timeout == null ? null : run.started().plus(timeout),
                "the run timeout of " + (timeout == null ? "" : RunControl.describe(timeout)) + " has passed",
                () -> publish(run, progress, mode, "the run was aborted before it ended"));
        RunInfo info = run.info();
        listeners.tell(listener -> listener.runStarted(info));
        Throwable failure = null;
        try {
            Selection selection = new Selection(configuration.select());
            List<TestScriptSource> sources = select(TestScriptDiscovery.discover(configuration.suites()), selection,
                    configuration.select());
            progress.found(sources);
            logStart(run, mode, sources);
            var scope = new TestScriptRunner.Scope(run, control, mode, selection, sources.size(), new CapabilityCheck());
            scheduler.runAll(run, sources, control,
                    (index, source) -> {
                        progress.started(index);
                        TestScriptResult result = testScripts.run(scope, index, source);
                        progress.finished(result);
                        return result;
                    },
                    (index, source, reason) -> {
                        TestScriptResult result = testScripts.notStarted(scope, index, source, reason);
                        progress.finished(result);
                        return result;
                    });
            if (control.stopReason() != null) {
                log.warn("The run ended early: {}", control.stopReason());
            }
        } catch (RuntimeException | Error e) {
            log.error("The run failed: {}", e.toString(), e);
            failure = e;
        }
        // without a failure every TestScript has a result, and the reason is never used
        RunResult result = publish(run, progress, mode,
                failure == null ? "the run ended" : "the run failed: " + failure);
        switch (failure) {
            case null -> {
                return result;
            }
            case RuntimeException e -> throw e;
            case Error e -> throw e;
            default -> throw new IllegalStateException(failure);
        }
    }

    /**
     * Writes the reports and tells the listeners, once per run: at its end, after an unexpected exception, or when a
     * shutdown cannot wait ({@link RunControl#reportNow()}). A TestScript without a result is {@code error} if it had
     * started, {@code skip} if not.
     *
     * @param reason why a TestScript has no result, for its message
     */
    private RunResult publish(RunContext run, RunProgress progress, RunMode mode, String reason) {
        return progress.publishOnce(() -> {
            List<TestScriptResult> all = new ArrayList<>();
            List<TestScriptSource> sources = progress.sources();
            for (int index = 1; index <= sources.size(); index++) {
                TestScriptResult result = progress.result(index);
                TestScriptSource source = sources.get(index - 1);
                all.add(result != null ? result : progress.isStarted(index) ? results.notEnded(index, source, reason)
                        : results.notStarted(index, source, reason));
            }
            RunResult published = reports.publish(run, new RunResult(run.runId(), run.runDirectory(), run.started(),
                    Duration.between(run.started(), clock.instant()), all, Map.of()), mode == RunMode.CHECK);
            listeners.tell(listener -> listener.runFinished(run.info(), published));
            return published;
        });
    }

    /**
     * The TestScripts selected by {@code select}, in discovery order; logs how many were left out. Reads a TestScript
     * only if its name, url or tests decide; a file that cannot be read stays in if its file name is selected, so
     * that its error is reported.
     */
    private List<TestScriptSource> select(List<TestScriptSource> found, Selection selection, SelectConfig select) {
        if (selection.all()) {
            return found;
        }
        TestScriptLoader loader = new TestScriptLoader(versions);
        List<TestScriptSource> selected = new ArrayList<>();
        for (TestScriptSource source : found) {
            if (selection.selectsByFileName(source)) {
                selected.add(source);
                continue;
            }
            TestScript testScript;
            try {
                testScript = loader.map(source);
            } catch (RuntimeException e) {
                testScript = null; // loaded again when it runs, which reports the problem
            }
            if (selection.selects(source, testScript)) {
                selected.add(source);
            }
        }
        log.info("Selected {} of {} TestScript(s) ({}); {} left out", selected.size(), found.size(),
                select.describe(), found.size() - selected.size());
        return selected;
    }

    private void logStart(RunContext run, RunMode mode, List<TestScriptSource> sources) {
        RunConfiguration c = run.configuration();
        log.info("FHIR TestScript Runner - {}", run.runId());
        if (mode == RunMode.CHECK) {
            log.info("  Mode:               check - the TestScripts are loaded and checked, nothing is sent");
        }
        if (mode == RunMode.RUN) {
            log.info("  FHIR server:        {}", c.fhirServer().base().orElse("- (TestScripts will be skipped)"));
        }
        if (c.fhirServer().oauth2() != null) {
            log.info("  OAuth2:             client {} at {}", c.fhirServer().oauth2().clientId(),
                    c.fhirServer().oauth2().tokenUrl());
        }
        log.info("  FHIR versions:      {}", versions.versions());
        log.info("  Results:            {}", run.runDirectory().toAbsolutePath());
        log.info("  Parallelism:        {}", c.execution().parallelism());
        log.info("  Rewrite references: {}", c.execution().rewriteReferences().name().toLowerCase(Locale.ROOT));
        log.info("  Profile validation: {}", validator.description());
        if (mode == RunMode.RUN) {
            log.info("  Communication logs: {}", c.reporting().communicationLog() ? run.communicationDirectory()
                    : "disabled");
        }
        c.suites().forEach(s -> log.info("  Suite '{}': {}{} (FHIR {})", s.name(),
                s.packageId() == null ? "" : "package " + s.packageId() + " in ", s.baseDir().toAbsolutePath(),
                s.fhirVersion()));
        c.suites().stream().filter(s -> !s.igs().isEmpty())
                .forEach(s -> log.info("  Suite '{}' validates with IGs {}", s.name(), s.igs()));
        if (!c.select().selectsAll()) {
            log.info("  Selected:           {}", c.select().describe());
        }
        log.info("{} TestScript(s) to {}", sources.size(), mode == RunMode.CHECK ? "check" : "run");
        for (int i = 0; i < sources.size(); i++) {
            log.info("  {}. {}", i + 1, sources.get(i).file());
        }
        if (sources.isEmpty()) {
            log.warn(c.select().selectsAll() ? "No TestScripts found in the configured suites"
                    : "No TestScript is selected (" + c.select().describe() + ")");
        }
    }
}
