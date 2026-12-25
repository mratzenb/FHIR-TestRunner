package at.hl7.testing.runner.workbench.run;

import at.hl7.testing.runner.core.report.ActionResult;
import at.hl7.testing.runner.core.report.Outcome;
import at.hl7.testing.runner.core.report.PhaseMessage;
import at.hl7.testing.runner.core.report.PhaseResult;
import at.hl7.testing.runner.core.report.RunResult;
import at.hl7.testing.runner.core.report.TestScriptResult;
import jakarta.annotation.Nullable;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * The runner's results as the API's records (ADR-0030: "the types of the API are records of the workbench, mapped from the core's
 * result records, not the core records themselves"). One mapping for a run that has just ended and one read back from its folder.
 */
final class RunViews {

    private RunViews() {
    }

    static String outcome(Outcome outcome) {
        return outcome.name().toLowerCase(Locale.ROOT);
    }

    static String file(Path source) {
        Path name = source.getFileName();
        return name == null ? source.toString() : name.toString();
    }

    static ActionView action(ActionResult action) {
        return new ActionView(action.kind(), action.description(), outcome(action.outcome()), action.message(),
                action.requestId(), action.warning());
    }

    private static PhaseMessageView message(PhaseMessage message) {
        return new PhaseMessageView(message.text(), message.warning(), message.requestId(), message.fixture());
    }

    static PhaseView phase(PhaseResult phase) {
        return new PhaseView(phase.kind().name().toLowerCase(Locale.ROOT), phase.name(), outcome(phase.outcome()),
                phase.duration().toMillis(), phase.assertionCount(),
                phase.messages().stream().map(RunViews::message).toList(),
                phase.actions().stream().map(RunViews::action).toList());
    }

    /** A TestScript that has ended. */
    static TestScriptView testScript(TestScriptResult result) {
        return new TestScriptView(result.index(), result.suite(), file(result.source()), blankToNull(result.name()),
                blankToNull(result.url()), result.fhirVersion() == null ? null : result.fhirVersion().name(),
                TestScriptView.FINISHED, outcome(result.outcome()), result.duration().toMillis(), result.fhirServers(),
                result.phases().stream().map(RunViews::phase).toList());
    }

    static List<TestScriptView> testScripts(RunResult result) {
        return result.testScripts().stream().map(RunViews::testScript).toList();
    }

    /** How many of the TestScripts are in which state, and how the ended ones ended. */
    static RunCounts counts(List<TestScriptView> testScripts) {
        int running = 0;
        int finished = 0;
        int pass = 0;
        int fail = 0;
        int error = 0;
        int skip = 0;
        for (TestScriptView testScript : testScripts) {
            if (TestScriptView.RUNNING.equals(testScript.state())) {
                running++;
            } else if (TestScriptView.FINISHED.equals(testScript.state())) {
                finished++;
                switch (testScript.outcome() == null ? "" : testScript.outcome()) {
                    case "pass" -> pass++;
                    case "fail" -> fail++;
                    case "error" -> error++;
                    case "skip" -> skip++;
                    default -> {
                    }
                }
            }
        }
        return new RunCounts(testScripts.size(), running, finished, pass, fail, error, skip);
    }

    /** The worst outcome of the TestScripts, as a run decides it; none while one has not ended or there is none. */
    @Nullable
    static String outcome(List<TestScriptView> testScripts) {
        if (testScripts.isEmpty() || testScripts.stream().anyMatch(t -> !TestScriptView.FINISHED.equals(t.state()))) {
            return null;
        }
        Outcome worst = Outcome.PASS;
        for (TestScriptView testScript : testScripts) {
            worst = worst.and(Outcome.valueOf(testScript.outcome().toUpperCase(Locale.ROOT)));
        }
        return outcome(worst);
    }

    static List<String> suites(List<TestScriptView> testScripts) {
        Set<String> suites = new LinkedHashSet<>();
        testScripts.forEach(t -> suites.add(t.suite()));
        return new ArrayList<>(suites);
    }

    static List<String> servers(List<TestScriptView> testScripts) {
        Set<String> servers = new LinkedHashSet<>();
        testScripts.forEach(t -> servers.addAll(t.servers()));
        return new ArrayList<>(servers);
    }

    static RunSummary summary(RunView view) {
        return new RunSummary(view.id(), view.mode(), view.state(), view.startedAt(), view.endedAt(), view.durationMs(),
                view.outcome(), view.counts(), view.suites());
    }

    @Nullable
    private static String blankToNull(String text) {
        return text == null || text.isBlank() ? null : text;
    }
}
