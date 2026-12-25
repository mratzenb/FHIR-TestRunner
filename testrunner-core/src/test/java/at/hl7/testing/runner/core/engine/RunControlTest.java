package at.hl7.testing.runner.core.engine;

import at.hl7.testing.runner.core.report.Outcome;
import at.hl7.testing.runner.core.report.PhaseKind;
import at.hl7.testing.runner.core.report.PhaseResult;
import at.hl7.testing.runner.core.report.RunResult;
import at.hl7.testing.runner.core.report.TestScriptResult;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static at.hl7.testing.runner.core.engine.Scripts.op;
import static at.hl7.testing.runner.core.engine.Scripts.responseCode;
import static at.hl7.testing.runner.core.engine.Scripts.script;
import static at.hl7.testing.runner.core.engine.Scripts.test;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.groups.Tuple.tuple;

/**
 * Run control (M2.3 of docs/wiki/review-2026-11.md, ADR-0013): run and TestScript timeouts, fail-fast and cancelling a run.
 * Deadlines are checked between actions; teardown and autodelete always run.
 */
class RunControlTest extends EngineTestBase {

    /** Answers take this long; the limits below are shorter, but long enough for loading on a slow machine. */
    private static final Duration SLOW = Duration.ofMillis(400);
    private static final Duration LIMIT = Duration.ofMillis(250);

    /** Two tests of two requests each, and a teardown that cleans up. */
    private void slowTestScript(String name) {
        harness.add(name, script()
                .test(test("first", op("search", "Patient", null, null, "?t=" + name + "-1", null),
                        op("search", "Patient", null, null, "?t=" + name + "-2", null)))
                .test(test("second", op("search", "Patient", null, null, "?t=" + name + "-3", null)))
                .teardown(op("search", "Patient", null, null, "?t=" + name + "-teardown", null))
                .build());
    }

    @Test
    void testScriptTimeoutStopsBetweenActionsSkipsTheRestAndStillTearsDown() {
        server.delay(SLOW);
        slowTestScript("ts");

        TestScriptResult result = harness.limits(null, LIMIT, false).runOne();

        assertThat(result.phases()).extracting(PhaseResult::name, PhaseResult::outcome).containsExactly(
                tuple("Setup", Outcome.PASS),
                tuple("first", Outcome.ERROR),
                tuple("second", Outcome.SKIP),
                tuple("Teardown", Outcome.PASS));
        assertThat(phase(result, "first").messages().getFirst())
                .isEqualTo("Stopped before the next action: the TestScript timeout of 0.25s has passed");
        assertThat(phase(result, "second").messages().getFirst())
                .isEqualTo("Skipped: the TestScript timeout of 0.25s has passed");
        assertThat(server.requests()).extracting(r -> r.query())
                .as("the request running when the time passed is not interrupted")
                .containsExactly("t=ts-1", "t=ts-teardown");
    }

    @Test
    void testScriptTimeoutAppliesToEachTestScriptOnItsOwn() {
        server.delay(SLOW);
        slowTestScript("a");
        slowTestScript("b");

        RunResult run = harness.limits(null, LIMIT, false).run();

        assertThat(run.testScripts()).extracting(TestScriptResult::outcome).containsExactly(Outcome.ERROR, Outcome.ERROR);
        assertThat(server.requests()).extracting(r -> r.query())
                .containsExactly("t=a-1", "t=a-teardown", "t=b-1", "t=b-teardown");
    }

    @Test
    void runTimeoutStopsTheRunningTestScriptAndSkipsTheOthers() {
        server.delay(SLOW);
        slowTestScript("a");
        slowTestScript("b");

        RunResult run = harness.limits(LIMIT, null, false).run();

        TestScriptResult a = run.testScripts().get(0);
        TestScriptResult b = run.testScripts().get(1);
        assertThat(a.outcome()).isEqualTo(Outcome.ERROR);
        assertThat(phase(a, "first").messages().getFirst()).endsWith("the run timeout of 0.25s has passed");
        assertThat(b.outcome()).isEqualTo(Outcome.SKIP);
        assertThat(b.phases()).singleElement().satisfies(p -> {
            assertThat(p.kind()).isEqualTo(PhaseKind.LOAD);
            assertThat(p.messages()).containsExactly("Not started: the run timeout of 0.25s has passed");
        });
        assertThat(server.requests()).extracting(r -> r.query()).containsExactly("t=a-1", "t=a-teardown");
    }

    @Test
    void failFastSkipsWhatHasNotStartedAfterTheFirstFailure() {
        harness.add("a", script().test(test("t", op("capabilities"), responseCode("200"))).build())
                .add("b", script().test(test("t", op("capabilities"), responseCode("500"))).build())
                .add("c", script().test(test("t", op("capabilities"), responseCode("200"))).build());

        RunResult run = harness.limits(null, null, true).run();

        assertThat(run.testScripts()).extracting(TestScriptResult::outcome)
                .containsExactly(Outcome.PASS, Outcome.FAIL, Outcome.SKIP);
        assertThat(run.testScripts().get(2).phases().getFirst().messages())
                .containsExactly("Not started: fail-fast: TestScript 02_b ended with FAIL");
        assertThat(server.requests()).hasSize(2);
    }

    @Test
    void withoutFailFastEveryTestScriptRuns() {
        harness.add("a", script().test(test("t", op("capabilities"), responseCode("500"))).build())
                .add("b", script().test(test("t", op("capabilities"), responseCode("200"))).build());

        assertThat(harness.run().testScripts()).extracting(TestScriptResult::outcome)
                .containsExactly(Outcome.FAIL, Outcome.PASS);
    }

    @Test
    void failFastLetsTheRunningTestScriptsFinishInParallel() {
        // The order is decided by latches, not by delays: a answers only once b is running, and b's second request
        // only once a has ended with FAIL – so c and d cannot be started before fail-fast has stopped the run.
        CountDownLatch bRunning = new CountDownLatch(1);
        CountDownLatch aFailed = new CountDownLatch(1);
        server.beforeAnswer(request -> {
            switch (String.valueOf(request.query())) {
                case "t=b-1" -> bRunning.countDown();
                case "t=a-1" -> await(bRunning);
                case "t=b-2" -> await(aFailed);
                default -> { }
            }
        });
        harness.listener(new RunListener() {
            @Override
            public void testScriptFinished(RunInfo run, TestScriptResult result) {
                if (result.outcome() == Outcome.FAIL) {
                    aFailed.countDown();
                }
            }
        });
        // discovery sorts by file name: a-fails comes first
        harness.add("a-fails", script().test(test("t", op("search", "Patient", null, null, "?t=a-1", null),
                responseCode("500"))).build());
        harness.add("b", script().test(test("t", op("search", "Patient", null, null, "?t=b-1", null),
                op("search", "Patient", null, null, "?t=b-2", null))).build());
        for (String name : List.of("c", "d")) {
            harness.add(name, script().test(test("t", op("capabilities"), op("capabilities"))).build());
        }

        RunResult run = harness.parallelism(2).limits(null, null, true).run();

        assertThat(run.testScripts().getFirst().outcome()).isEqualTo(Outcome.FAIL);
        assertThat(run.testScripts().get(1).outcome()).as("running when the first one failed").isEqualTo(Outcome.PASS);
        assertThat(run.testScripts().subList(2, 4)).extracting(TestScriptResult::outcome)
                .containsExactly(Outcome.SKIP, Outcome.SKIP);
    }

    /** Waits for the other side; a test that is wrong fails on its assertions after the limit, it does not hang. */
    private static void await(CountDownLatch latch) {
        try {
            latch.await(10, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    @Test
    void cancelledRunEndsTheRunningTestScriptAndReportsTheOthersAsSkipped() throws Exception {
        server.delay(SLOW);
        slowTestScript("a");
        slowTestScript("b");
        RunControl control = new RunControl();
        Thread canceller = Thread.ofPlatform().start(() -> {
            while (server.requests().isEmpty()) {
                Thread.onSpinWait();
            }
            control.cancel("the runner was stopped");
        });

        RunResult run = harness.control(control).run();
        canceller.join();

        assertThat(control.isCancelled()).isTrue();
        assertThat(run.testScripts()).extracting(TestScriptResult::outcome).containsExactly(Outcome.ERROR, Outcome.SKIP);
        assertThat(phase(run.testScripts().getFirst(), "first").messages())
                .containsExactly("Stopped before the next action: the runner was stopped");
        assertThat(server.requests()).extracting(r -> r.query()).containsExactly("t=a-1", "t=a-teardown");
        assertThat(run.reportFiles()).as("reports are written").containsKeys("junit", "summary", "json");
    }

    /** M2.4: whatever ends a run, the reports are written. */
    @Test
    void anUnexpectedErrorStillWritesTheReportsWithTheResultsSoFar() {
        harness.add("a", script().test(test("t", op("capabilities"), responseCode("200"))).build())
                .add("b", script().test(test("t", op("capabilities"))).build())
                .failingOn("b", new StackOverflowError("a bug in a version module"));
        List<RunResult> reported = new ArrayList<>();
        harness.listener(new RunListener() {
            @Override
            public void runFinished(RunInfo run, RunResult result) {
                reported.add(result);
            }
        });

        assertThatThrownBy(harness::run).isInstanceOf(StackOverflowError.class);

        assertThat(reported).singleElement().satisfies(run -> {
            assertThat(run.testScripts()).extracting(TestScriptResult::outcome).containsExactly(Outcome.PASS, Outcome.ERROR);
            assertThat(run.testScripts().get(1).phases().getFirst().messages().getFirst())
                    .isEqualTo("Did not end: the run failed: java.lang.StackOverflowError: a bug in a version module");
            assertThat(run.reportFiles()).containsKeys("junit", "summary", "json");
            assertThat(run.reportFiles().get("junit")).content().contains("<testsuite name=\"TS\"", "errors=\"1\"");
        });
    }

    @Test
    void reportNowWritesTheReportsWhileTheRunIsStillGoingAndOnlyOnce() throws Exception {
        server.delay(SLOW);
        slowTestScript("a");
        slowTestScript("b");
        RunControl control = new RunControl();
        List<RunResult> reported = new CopyOnWriteArrayList<>();
        harness.control(control).listener(new RunListener() {
            @Override
            public void runFinished(RunInfo run, RunResult result) {
                reported.add(result);
            }
        });
        Thread shutdown = Thread.ofPlatform().start(() -> {
            while (server.requests().isEmpty()) {
                Thread.onSpinWait();
            }
            control.cancel("the runner was stopped");
            control.reportNow();
        });

        RunResult run = harness.run();
        shutdown.join();

        assertThat(control.isFinished()).isTrue();
        assertThat(reported).as("written once, by reportNow").singleElement().isSameAs(run);
        assertThat(run.testScripts()).extracting(TestScriptResult::outcome).containsExactly(Outcome.ERROR, Outcome.SKIP);
        assertThat(run.testScripts().getFirst().phases().getFirst().messages())
                .containsExactly("Did not end: the run was aborted before it ended");
        assertThat(run.testScripts().get(1).phases().getFirst().messages())
                .containsExactly("Not started: the run was aborted before it ended");
        assertThat(server.requests()).extracting(r -> r.query())
                .as("the run went on and cleaned up after the reports were written")
                .containsExactly("t=a-1", "t=a-teardown");
    }

    @Test
    void aListenerThatThrowsDoesNotStopTheRun() {
        harness.add("a", script().test(test("t", op("capabilities"))).build())
                .add("b", script().test(test("t", op("capabilities"))).build())
                .listener(new RunListener() {
                    @Override
                    public void testScriptFinished(RunInfo run, TestScriptResult result) {
                        throw new IllegalStateException("broken listener");
                    }
                });

        RunResult run = harness.run();

        assertThat(run.testScripts()).extracting(TestScriptResult::outcome).containsExactly(Outcome.PASS, Outcome.PASS);
        assertThat(run.reportFiles()).containsKeys("junit", "summary", "json");
    }

    @Test
    void finishedAlsoWhenTheConfigurationIsInvalid() {
        RunControl control = new RunControl();
        harness.noServer().parallelism(0).control(control);

        assertThatThrownBy(harness::run).isInstanceOf(ConfigurationException.class);
        assertThat(control.isFinished()).as("a shutdown hook waiting for the run returns at once").isTrue();
    }

    @Test
    void aRunControlControlsOneRun() {
        RunControl control = new RunControl();
        harness.add("ts", script().test(test("t", op("capabilities"))).build()).control(control).run();

        assertThatThrownBy(() -> harness.control(control).run()).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("one run");
    }
}
