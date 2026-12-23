package at.hl7.testing.runner.core.engine;

import at.hl7.testing.runner.core.report.ActionFinished;
import at.hl7.testing.runner.core.report.ActionResult;
import at.hl7.testing.runner.core.report.Outcome;
import at.hl7.testing.runner.core.report.PhaseKind;
import at.hl7.testing.runner.core.report.RunResult;
import at.hl7.testing.runner.core.report.TestScriptResult;
import at.hl7.testing.runner.core.report.TestScriptStarted;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static at.hl7.testing.runner.core.engine.Scripts.op;
import static at.hl7.testing.runner.core.engine.Scripts.responseCode;
import static at.hl7.testing.runner.core.engine.Scripts.script;
import static at.hl7.testing.runner.core.engine.Scripts.test;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * The events a {@link RunListener} gets while a run goes on (ADR-0030): a TestScript starts, each of its actions ends,
 * the TestScript ends – the same results the reports have, only earlier.
 */
class RunEventsTest extends EngineTestBase {

    /** Records every event in the order it arrived, from every thread. */
    private static final class Recorder implements RunListener {

        final List<String> events = new CopyOnWriteArrayList<>();
        final List<TestScriptStarted> started = new CopyOnWriteArrayList<>();
        final List<ActionFinished> actions = new CopyOnWriteArrayList<>();

        @Override
        public void testScriptStarted(RunInfo run, TestScriptStarted testScript) {
            started.add(testScript);
            events.add("started " + testScript.index());
        }

        @Override
        public void actionFinished(RunInfo run, ActionFinished action) {
            actions.add(action);
            events.add("action " + action.index());
        }

        @Override
        public void testScriptFinished(RunInfo run, TestScriptResult result) {
            events.add("finished " + result.index());
        }
    }

    @Test
    void aTestScriptStartsItsActionsEndAndItEnds() {
        Recorder recorder = new Recorder();
        harness.listener(recorder).add("ts", script().test(test("read", op("capabilities"), responseCode("200"),
                responseCode("404"))).build());

        RunResult run = harness.run();

        assertThat(recorder.events).containsExactly("started 1", "action 1", "action 1", "action 1", "finished 1");
        assertThat(recorder.started).singleElement().satisfies(started -> {
            assertThat(started.index()).isEqualTo(1);
            assertThat(started.total()).isEqualTo(1);
            assertThat(started.suite()).isNotEmpty();
            assertThat(started.source().getFileName().toString()).isEqualTo("ts.json");
        });
        assertThat(recorder.actions).extracting(ActionFinished::phase, ActionFinished::phaseName)
                .containsOnly(org.assertj.core.groups.Tuple.tuple(PhaseKind.TEST, "read"));
        assertThat(recorder.actions).extracting(a -> a.action().kind(), a -> a.action().outcome())
                .containsExactly(org.assertj.core.groups.Tuple.tuple(ActionResult.OPERATION, Outcome.PASS),
                        org.assertj.core.groups.Tuple.tuple(ActionResult.ASSERT, Outcome.PASS),
                        org.assertj.core.groups.Tuple.tuple(ActionResult.ASSERT, Outcome.FAIL));
        assertThat(recorder.actions).as("the request id leads to the exchange")
                .allSatisfy(a -> assertThat(a.action().requestId()).isEqualTo("REQ-0001"));
        assertThat(run.testScripts().getFirst().phases().stream().flatMap(p -> p.actions().stream()).toList())
                .as("the events carry the results of the report")
                .containsExactlyElementsOf(recorder.actions.stream().map(ActionFinished::action).toList());
    }

    @Test
    void aTestScriptThatCannotBeLoadedStartsAndEndsWithoutActions() {
        Recorder recorder = new Recorder();
        harness.listener(recorder).add("bad", null);

        harness.run();

        assertThat(recorder.events).containsExactly("started 1", "finished 1");
    }

    @Test
    void aTestScriptThatWasNotStartedIsOnlyFinished() {
        Recorder recorder = new Recorder();
        harness.listener(recorder).limits(null, null, true)
                .add("a", script().test(test("t", op("capabilities"), responseCode("404"))).build())
                .add("b", script().test(test("t", op("capabilities"))).build());

        RunResult run = harness.run();

        assertThat(run.testScripts()).extracting(TestScriptResult::outcome).containsExactly(Outcome.FAIL, Outcome.SKIP);
        assertThat(recorder.events).containsExactly("started 1", "action 1", "action 1", "finished 1", "finished 2");
    }

    @Test
    void parallelTestScriptsEachKeepTheirOwnOrder() {
        Recorder recorder = new Recorder();
        harness.listener(recorder).parallelism(3);
        for (String name : List.of("a", "b", "c")) {
            harness.add(name, script().test(test("t", op("capabilities"), responseCode("200"))).build());
        }

        harness.run();

        for (int index = 1; index <= 3; index++) {
            String prefix = " " + index;
            assertThat(recorder.events.stream().filter(e -> e.endsWith(prefix)).toList())
                    .containsExactly("started" + prefix, "action" + prefix, "action" + prefix, "finished" + prefix);
        }
    }

    @Test
    void checkModeStartsAndFinishesButRunsNoAction() {
        Recorder recorder = new Recorder();
        harness.listener(recorder).add("ts", script().test(test("t", op("capabilities"))).build());

        harness.check();

        assertThat(recorder.events).containsExactly("started 1", "finished 1");
    }

    @Test
    void anActionListenerThatThrowsDoesNotStopTheTestScript() {
        harness.listener(new RunListener() {
            @Override
            public void actionFinished(RunInfo run, ActionFinished action) {
                throw new IllegalStateException("broken listener");
            }
        }).add("ts", script().test(test("t", op("capabilities"), responseCode("200"))).build());

        RunResult run = harness.run();

        assertThat(run.outcome()).isEqualTo(Outcome.PASS);
    }
}
