package at.hl7.testing.runner.core.engine;

import at.hl7.testing.runner.core.model.FhirVersion;
import at.hl7.testing.runner.core.model.TestDefinition;
import at.hl7.testing.runner.core.model.TestScript;
import at.hl7.testing.runner.core.report.ActionFinished;
import at.hl7.testing.runner.core.report.Outcome;
import at.hl7.testing.runner.core.report.PhaseKind;
import at.hl7.testing.runner.core.report.PhaseMessage;
import at.hl7.testing.runner.core.report.PhaseResult;
import at.hl7.testing.runner.core.report.TestScriptResult;
import at.hl7.testing.runner.core.report.TestScriptStarted;
import at.hl7.testing.runner.core.source.LoadedTestScript;
import at.hl7.testing.runner.core.source.TestScriptLoader;
import at.hl7.testing.runner.core.source.TestScriptSource;
import at.hl7.testing.runner.core.spi.FhirVersionRegistry;
import at.hl7.testing.runner.core.spi.ProfileValidator;
import at.hl7.testing.runner.core.spi.TestScriptFormatException;
import at.hl7.testing.runner.core.spi.ValidationRequest;
import at.hl7.testing.runner.core.spi.ValidationResult;
import at.hl7.testing.runner.core.spi.ValidatorUnavailableException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Takes one TestScript of a run from its file to its result: loads it, applies the checks before sending and executes it, or
 * stops after the checks in {@link RunMode#CHECK}. Thread-safe; the TestScripts of a run may go through it in parallel.
 */
final class TestScriptRunner {

    private static final Logger log = LoggerFactory.getLogger(TestScriptRunner.class);

    private final TestScriptLoader loader;
    private final ProfileValidator validator;
    private final ExecutionFactory executions;
    private final TestScriptResults results;
    private final RunListeners listeners;
    private final Clock clock;

    TestScriptRunner(FhirVersionRegistry versions, ProfileValidator validator, ExecutionFactory executions,
                     TestScriptResults results, RunListeners listeners, Clock clock) {
        this.loader = new TestScriptLoader(versions);
        this.validator = validator;
        this.executions = executions;
        this.results = results;
        this.listeners = listeners;
        this.clock = clock;
    }

    /**
     * What the TestScripts of a run have in common.
     *
     * @param total        how many TestScripts the run has
     * @param capabilities keeps the CapabilityStatements of the servers for the run
     */
    record Scope(RunContext run, RunControl control, RunMode mode, Selection selection, int total,
                 CapabilityCheck capabilities) {
    }

    /** Runs or checks one TestScript; never throws, every problem ends up in the result. */
    TestScriptResult run(Scope scope, int index, TestScriptSource source) {
        String label = "%02d_%s".formatted(index, source.baseName());
        MDC.put(TestRunner.MDC_TEST_SCRIPT, label);
        try {
            log.info("===== TestScript {}/{}: {}", index, scope.total(), source.file());
            TestScriptStarted started = new TestScriptStarted(index, scope.total(), source.suite().name(), source.file());
            listeners.tell(listener -> listener.testScriptStarted(scope.run().info(), started));
            TestScriptResult result = result(scope, index, label, source);
            logFinished(result);
            if (scope.mode() == RunMode.RUN && scope.run().configuration().execution().failFast()
                    && (result.outcome() == Outcome.FAIL || result.outcome() == Outcome.ERROR)) {
                scope.control().stopStarting("fail-fast: TestScript " + label + " ended with " + result.outcome());
            }
            listeners.tell(listener -> listener.testScriptFinished(scope.run().info(), result));
            return result;
        } finally {
            MDC.remove(TestRunner.MDC_TEST_SCRIPT);
        }
    }

    /** The result of a TestScript that is not started any more. The listeners are told like for every other TestScript. */
    TestScriptResult notStarted(Scope scope, int index, TestScriptSource source, String reason) {
        log.warn("TestScript {} not started: {}", source.file().getFileName(), reason);
        TestScriptResult result = results.notStarted(index, source, reason);
        listeners.tell(listener -> listener.testScriptFinished(scope.run().info(), result));
        return result;
    }

    private TestScriptResult result(Scope scope, int index, String label, TestScriptSource source) {
        Instant started = clock.instant();
        try {
            LoadedTestScript complete = loader.load(source);
            LoadedTestScript loaded = selected(complete, scope.selection());
            Map<String, String> leftOut = TestScriptChecks.keptBy(complete.testScript().tests().stream()
                    .filter(t -> !scope.selection().selects(t)).toList());
            return checkAndExecute(scope, index, label, loaded, leftOut, started);
        } catch (TestScriptFormatException | ValidatorUnavailableException e) {
            log.error("TestScript {} could not be loaded: {}", source.file().getFileName(), e.getMessage());
            FhirVersion version = e instanceof TestScriptFormatException format ? format.fhirVersion().orElse(null) : null;
            return results.notLoaded(index, source, version, started, "Load",
                    "TestScript could not be loaded: " + e.getMessage());
        } catch (RuntimeException e) {
            log.error("Unexpected error in TestScript {}: {}", source.file().getFileName(), e.toString(), e);
            return results.notLoaded(index, source, null, started, "Unexpected error", "Unexpected error: " + e);
        }
    }

    /**
     * The TestScript with only its selected tests; setup and teardown stay. Tests left out are neither run nor
     * reported, and the checks before sending see only what runs.
     */
    private static LoadedTestScript selected(LoadedTestScript loaded, Selection selection) {
        if (!selection.selectsTests()) {
            return loaded;
        }
        TestScript testScript = loaded.testScript();
        List<TestDefinition> tests = selection.tests(testScript);
        if (tests.size() == testScript.tests().size()) {
            return loaded;
        }
        log.info("{} of {} test(s) selected: {}", tests.size(), testScript.tests().size(),
                tests.stream().map(TestDefinition::name).toList());
        return loaded.withTestScript(testScript.withTests(tests));
    }

    /**
     * @param leftOut where the responseIds and requestIds of the tests left out by the selection are kept
     */
    private TestScriptResult checkAndExecute(Scope scope, int index, String label, LoadedTestScript loaded,
                                             Map<String, String> leftOut, Instant started) {
        TestScript testScript = loaded.testScript();
        log.info("TestScript '{}' ({}, FHIR {})", testScript.displayName(),
                testScript.url() == null ? "no url" : testScript.url(), testScript.fhirVersion());
        log.debug("{} fixture(s), {} variable(s), {} profile(s), {} test(s)", testScript.fixtures().size(),
                testScript.variables().size(), testScript.profiles().size(), testScript.tests().size());
        loaded.readWarnings().forEach(w -> log.warn("Ignored while reading the TestScript: {}", w));

        Map<String, String> builtIn = ExecutionFactory.builtInValues(scope.run(), index, started);
        List<String> unsupported = logged(TestScriptChecks.unsupportedWarnings(testScript));
        List<String> problems = new ArrayList<>(loaded.problems());
        problems.addAll(TestScriptChecks.problems(testScript, loaded.fixtureResources(), builtIn.keySet(), leftOut));
        problems.addAll(validate(scope.run(), loaded));
        if (!problems.isEmpty()) {
            return invalid(scope, index, loaded, started, problems, unsupported);
        }
        if (scope.mode() == RunMode.CHECK) {
            return checked(index, loaded, started, unsupported);
        }
        return execute(scope, index, label, loaded, started, builtIn, unsupported);
    }

    /** The result of a TestScript that cannot run: phase {@code Load} is {@code error} with every problem. */
    private TestScriptResult invalid(Scope scope, int index, LoadedTestScript loaded, Instant started,
                                     List<String> problems, List<String> unsupported) {
        problems.forEach(p -> log.error("{}", p));
        List<PhaseMessage> messages = new ArrayList<>();
        messages.add(PhaseMessage.of("TestScript is not valid: " + String.join("; ", problems)));
        messages.addAll(asWarnings(readWarnings(loaded)));
        messages.addAll(asWarnings(unsupported));
        List<PhaseResult> phases = new ArrayList<>();
        phases.add(load(Outcome.ERROR, started, messages));
        if (scope.mode() == RunMode.RUN) {
            phases.addAll(TestScriptResults.skipped(loaded.testScript().tests(), "Skipped: the TestScript is not valid"));
        }
        return results.of(index, loaded, List.of(), started, phases);
    }

    /**
     * The result of a TestScript without problems in check mode: phase {@code Load} passed, with every warning a run
     * would give before sending anything.
     */
    private TestScriptResult checked(int index, LoadedTestScript loaded, Instant started, List<String> unsupported) {
        List<String> warnings = new ArrayList<>(readWarnings(loaded));
        warnings.addAll(unsupported);
        warnings.addAll(logged(TestScriptChecks.orderWarnings(loaded.testScript(), loaded.fixtureResources())));
        log.info("TestScript '{}' has no problems ({} test(s); check mode, nothing sent)",
                loaded.testScript().displayName(), loaded.testScript().tests().size());
        return results.of(index, loaded, List.of(), started, List.of(load(Outcome.PASS, started, asWarnings(warnings))));
    }

    /** Runs a TestScript that has no problems, if its servers are configured. */
    private TestScriptResult execute(Scope scope, int index, String label, LoadedTestScript loaded, Instant started,
                                     Map<String, String> builtIn, List<String> unsupported) {
        TestScript testScript = loaded.testScript();
        RunContext run = scope.run();
        var suite = loaded.source().suite();
        Destinations.Mapping servers = Destinations.map(run.configuration(), suite, testScript);
        if (!servers.problems().isEmpty()) {
            servers.problems().forEach(p -> log.error("{}", p));
            return notExecuted(index, loaded, started, load(Outcome.ERROR, started,
                    List.of(PhaseMessage.of("The servers of the TestScript are not configured: "
                            + String.join("; ", servers.problems())))),
                    "Skipped: the servers of the TestScript are not configured");
        }
        if (servers.servers().isEmpty()) {
            log.warn("TestScript '{}' skipped: no FHIR server configured", testScript.displayName());
            String reason = "Skipped: no FHIR server configured";
            return notExecuted(index, loaded, started, PhaseResult.skipped(PhaseKind.SETUP, "Setup", 0, reason), reason);
        }
        if (servers.several()) {
            servers.servers().forEach((destination, server) -> log.info("Destination {} is {}",
                    Destinations.describe(testScript, destination), server.base().orElseThrow()));
        }

        List<String> warnings = new ArrayList<>(unsupported);
        warnings.addAll(logged(TestScriptChecks.orderWarnings(testScript, loaded.fixtureResources())));
        warnings.addAll(logged(servers.servers().values().stream()
                .flatMap(server -> TestScriptChecks.headerWarnings(server).stream()).distinct().toList()));
        ActionObserver observer = (phase, phaseName, action) -> listeners.tell(listener ->
                listener.actionFinished(run.info(), new ActionFinished(index, phase, phaseName, action)));
        ExecutionEnvironment environment = executions.create(run, label, suite, servers, scope.capabilities(), builtIn,
                warnings, deadline(scope, started), observer);
        List<PhaseResult> phases = new TestScriptExecution(loaded, environment).run();
        return results.of(index, loaded, servers.bases(), started, phases);
    }

    /** The result of a TestScript whose servers are missing: the phase that says so, then every test {@code skip}. */
    private TestScriptResult notExecuted(int index, LoadedTestScript loaded, Instant started, PhaseResult first,
                                         String reason) {
        List<PhaseResult> phases = new ArrayList<>();
        phases.add(first);
        phases.addAll(TestScriptResults.skipped(loaded.testScript().tests(), reason));
        return results.of(index, loaded, List.of(), started, phases);
    }

    private Deadline deadline(Scope scope, Instant started) {
        Duration timeout = scope.run().configuration().execution().testScriptTimeout();
        return new Deadline(scope.control(), clock, timeout == null ? null : started.plus(timeout),
                "the TestScript timeout of " + (timeout == null ? "" : RunControl.describe(timeout)) + " has passed");
    }

    /** Validates the TestScript itself against the base specification of its version. */
    private List<String> validate(RunContext run, LoadedTestScript loaded) {
        if (!run.configuration().validation().validateTestScripts() || !validator.isEnabled()) {
            log.debug("TestScript validation skipped (disabled)");
            return List.of();
        }
        // the suite's profiles folder and IGs are passed although a TestScript needs none of them: in server mode,
        // validations with the same FHIR version, folder and IGs share one validator server
        var suite = loaded.source().suite();
        ValidationResult result = validator.validate(new ValidationRequest(loaded.original(),
                loaded.testScript().fhirVersion(), null, suite.resolvedProfilesDir(), suite.igs()));
        if (!result.isValid()) {
            return List.of("TestScript is not valid FHIR " + loaded.testScript().fhirVersion() + ":\n"
                    + ValidationResult.describe(result.errors()));
        }
        log.info("TestScript is valid FHIR {}", loaded.testScript().fhirVersion());
        return List.of();
    }

    /** The phase {@code Load} with this outcome. */
    private PhaseResult load(Outcome outcome, Instant started, List<PhaseMessage> messages) {
        return new PhaseResult(PhaseKind.LOAD, "Load", outcome, results.since(started), 0, List.of(), messages);
    }

    /** What the FHIR version module ignored while reading the TestScript, as warnings. */
    private static List<String> readWarnings(LoadedTestScript loaded) {
        return loaded.readWarnings().stream().map(w -> "Ignored while reading the TestScript: " + w).toList();
    }

    private static List<PhaseMessage> asWarnings(List<String> warnings) {
        return warnings.stream().map(PhaseMessage::warning).toList();
    }

    /** Writes the warnings to the log and returns them. */
    private static List<String> logged(List<String> warnings) {
        warnings.forEach(w -> log.warn("{}", w));
        return warnings;
    }

    private static void logFinished(TestScriptResult result) {
        String line = "TestScript '{}' finished: {} ({} ms)";
        Object[] args = {result.name(), result.outcome(), result.duration().toMillis()};
        if (result.outcome() == Outcome.PASS) {
            log.info(line, args);
        } else if (result.outcome() == Outcome.SKIP) {
            log.warn(line, args);
        } else {
            log.error(line, args);
        }
    }
}
