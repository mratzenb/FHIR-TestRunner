package at.hl7.testing.runner.workbench.run;

import at.hl7.testing.runner.core.config.ValidationConfig;
import at.hl7.testing.runner.testsupport.InMemoryFhirServer;
import at.hl7.testing.runner.workbench.Samples;
import at.hl7.testing.runner.workbench.WorkbenchFixture;
import at.hl7.testing.runner.workbench.common.WorkbenchException;
import at.hl7.testing.runner.workbench.explore.RawExchange;
import at.hl7.testing.runner.workbench.validate.StubBackends;
import at.hl7.testing.runner.workbench.validate.ValidatorBackends;
import at.hl7.testing.runner.workbench.workspace.IgEntry;
import at.hl7.testing.runner.workbench.workspace.IgSource;
import at.hl7.testing.runner.workbench.workspace.OAuth2Profile;
import at.hl7.testing.runner.workbench.workspace.ServerProfile;
import at.hl7.testing.runner.workbench.workspace.Suite;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.LongStream;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Runs from the workbench (ADR-0028 P3): the runner's own run with a configuration built from the workspace's profiles, its
 * folder as the record, events in order, one run at a time, cancel, secrets for one run, and a history that is the folders of
 * {@code runs/} whoever made them.
 */
class RunsTest {

    static final long WAIT_SECONDS = 30;

    @TempDir
    Path workspace;
    @TempDir
    Path cache;
    StubBackends backends = new StubBackends();
    WorkbenchFixture fixture;
    InMemoryFhirServer server;
    Runs runs;
    Path root;

    /** A clock that moves a second with every reading: a run's folder is named after its start. */
    static final class Ticking extends Clock {

        private final AtomicLong seconds = new AtomicLong(Instant.parse("2026-12-23T10:00:00Z").getEpochSecond());

        @Override
        public ZoneId getZone() {
            return ZoneId.systemDefault();
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return Instant.ofEpochSecond(seconds.incrementAndGet());
        }
    }

    @BeforeEach
    void start() {
        fixture = new WorkbenchFixture(workspace, cache, backends, new Ticking());
        server = InMemoryFhirServer.start("4.0.1");
        runs = fixture.workbench.runs();
        fixture.workbench.servers().create(new ServerProfile("local", "Local", server.baseUrl(), Map.of(), null, "R4", null,
                null));
        fixture.workbench.suites().create(new Suite("s1", "s1", "R4", List.of(), "local", null));
        root = fixture.workbench.workspace().root().resolve("s1");
        Samples.write(root.resolve("Test_Scripts"), "TestScript-alpha.json", Samples.containedTestScript("alpha"));
        Samples.write(root.resolve("Test_Scripts"), "TestScript-beta.json", Samples.containedTestScript("beta"));
    }

    @AfterEach
    void stop() {
        fixture.close();
        server.close();
    }

    /** Follows a run to its last event; the events, in order. */
    @SuppressWarnings("try")
    List<RunEvent> follow(String id) throws Exception {
        List<RunEvent> events = new CopyOnWriteArrayList<>();
        CountDownLatch last = new CountDownLatch(1);
        try (AutoCloseable subscription = runs.subscribe(id, 0, event -> {
            events.add(event);
            if (event.endsStream()) {
                last.countDown();
            }
        })) {
            assertThat(last.await(WAIT_SECONDS, TimeUnit.SECONDS)).as("the run ends").isTrue();
        }
        return events;
    }

    RunView run(StartRun request) throws Exception {
        String id = runs.start(request).id();
        follow(id);
        return runs.get(id);
    }

    static WorkbenchException.Kind kindOf(Throwable e) {
        return ((WorkbenchException) e).kind();
    }

    // ---- before a run

    @Test
    void aPreviewSaysWhatARunWouldDoAndSendsNothing() {
        RunPreview preview = runs.preview(StartRun.of("s1"));

        assertThat(preview.ready()).isTrue();
        assertThat(preview.problems()).isEmpty();
        assertThat(preview.testScripts()).extracting(ListedTestScript::file).containsExactly("TestScript-alpha.json",
                "TestScript-beta.json");
        assertThat(preview.testScripts()).extracting(ListedTestScript::index).containsExactly(1, 2);
        assertThat(preview.suites()).singleElement().satisfies(s -> {
            assertThat(s.name()).isEqualTo("s1");
            assertThat(s.server()).isEqualTo("local");
            assertThat(s.serverUrl()).isEqualTo(server.baseUrl());
        });
        assertThat(preview.effectiveConfig()).contains("base-url: \"" + server.baseUrl() + "\"", "name: \"s1\"");
        assertThat(preview.warnings()).anyMatch(w -> w.contains("No validator is available"));
        assertThat(server.requests()).isEmpty();
        assertThat(workspace.resolve("runs")).doesNotExist();
    }

    @Test
    void whatKeepsARunFromStartingIsSaidBeforeAnythingStarts() throws IOException {
        fixture.workbench.suites().create(new Suite("loose", "loose", "AUTO", List.of(), null, null));
        Samples.write(fixture.workbench.workspace().root().resolve("loose").resolve("Test_Scripts"), "TestScript-x.json",
                Samples.containedTestScript("x"));
        fixture.workbench.suites().create(new Suite("empty", "empty", "R4", List.of(), "local", null));
        Files.createDirectories(fixture.workbench.workspace().root().resolve("empty"));
        fixture.workbench.suites().create(new Suite("ghost", "ghost", "R4", List.of(), "local", null));

        assertThat(runs.preview(StartRun.of()).problems()).containsExactly("Choose at least one suite to run");
        assertThat(runs.preview(StartRun.of("nope")).problems()).containsExactly("There is no suite 'nope'");
        assertThat(runs.preview(StartRun.of("s1", "s1")).problems()).contains("A suite is chosen twice");
        assertThat(runs.preview(StartRun.of("loose")).problems()).containsExactly("The suite 'loose' has no server: bind one"
                + " to the suite, or choose one for the run");
        assertThat(runs.preview(StartRun.of("loose").onServer("nobody")).problems()).containsExactly("There is no server"
                + " 'nobody'");
        assertThat(runs.preview(StartRun.of("s1").inMode("jog")).problems()).containsExactly("The mode is run or check, not"
                + " 'jog'");
        assertThat(runs.preview(StartRun.of("s1").withOptions(new RunOptions(0, 0L, -5L, null, null))).problems())
                .hasSize(3).anyMatch(p -> p.contains("Parallelism is 1 to 32, not 0"));
        assertThat(runs.preview(StartRun.of("empty")).problems()).anyMatch(p -> p.contains("has no Test_Scripts folder"));
        assertThat(runs.preview(StartRun.of("ghost")).problems()).containsExactly("The folder of the suite 'ghost' does not"
                + " exist (ghost)");
        assertThat(runs.preview(StartRun.of("s1").selecting(List.of("*nothing*"), null)).problems())
                .containsExactly("The selection matches no TestScript");
        assertThat(runs.preview(StartRun.of("s1").selecting(List.of(" "), null)).problems())
                .anyMatch(p -> p.contains("is empty"));
        assertThatThrownBy(() -> runs.start(StartRun.of("nope"))).satisfies(e -> {
            assertThat(kindOf(e)).isEqualTo(WorkbenchException.Kind.VALIDATION);
            assertThat(((WorkbenchException) e).problems()).containsExactly("There is no suite 'nope'");
        });
        assertThat(workspace.resolve("runs")).doesNotExist();
    }

    @Test
    void aSuiteThatUsesIgsNeedsAPinnedVersionAndIgsThatResolve() {
        fixture.workbench.igs().create(new IgEntry("ex", "Example", IgSource.ofPackage("example.ig#1.0.0"), "R4", null));
        fixture.workbench.igs().create(new IgEntry("gone", "Gone", IgSource.ofPackage("no.such.ig#9.9.9"), "R4", null));
        fixture.workbench.suites().create(new Suite("auto", "auto", "AUTO", List.of("ex"), "local", null));
        fixture.workbench.suites().create(new Suite("broken", "broken", "R4", List.of("gone"), "local", null));
        Samples.write(fixture.workbench.workspace().root().resolve("auto").resolve("Test_Scripts"), "TestScript-a.json",
                Samples.containedTestScript("a"));
        Samples.write(fixture.workbench.workspace().root().resolve("broken").resolve("Test_Scripts"), "TestScript-b.json",
                Samples.containedTestScript("b"));

        assertThat(runs.preview(StartRun.of("auto")).problems()).anyMatch(p -> p.contains("'auto' uses IGs, so its FHIR"
                + " version must be R4 or R5"));
        assertThat(runs.preview(StartRun.of("broken")).problems()).anyMatch(p -> p.contains("The IG 'gone' of the suite"
                + " 'broken' cannot be resolved"));
    }

    @Test
    void theIgsOfASuiteAreInTheConfigurationWithTheVersionFoundAndWhatTheyWereAskedAs() {
        fixture.workbench.igs().create(new IgEntry("ex", "Example", IgSource.ofPackage("example.ig#1.0.x"), "R4", null));
        fixture.workbench.suites().update("s1", new Suite("s1", "s1", "R4", List.of("ex"), "local", null));

        RunPreview preview = runs.preview(StartRun.of("s1"));

        assertThat(preview.problems()).isEmpty();
        assertThat(preview.suites().getFirst().igs()).containsExactly("example.ig#1.0.0");
        assertThat(preview.suites().getFirst().validatorCost()).contains("managed validator for FHIR R4");
        assertThat(preview.effectiveConfig()).contains("# IG entry 'ex', asked as example.ig#1.0.x, resolved to example.ig#1.0.0",
                "- \"example.ig#1.0.0\"", "fhir-version: \"R4\"");
    }

    // ---- a run

    @Test
    void aRunIsTheRunnersRunAndItsFolderIsTheRecord() throws Exception {
        String id = runs.start(StartRun.of("s1")).id();
        List<RunEvent> events = follow(id);

        RunView view = runs.get(id);
        assertThat(id).startsWith("run_");
        assertThat(view.state()).isEqualTo("finished");
        assertThat(view.mode()).isEqualTo("run");
        assertThat(view.outcome()).isEqualTo("pass");
        assertThat(view.counts()).isEqualTo(new RunCounts(2, 0, 2, 2, 0, 0, 0));
        assertThat(view.suites()).containsExactly("s1");
        assertThat(view.servers()).containsExactly(server.baseUrl());
        assertThat(view.testScripts()).extracting(TestScriptView::file).containsExactly("TestScript-alpha.json",
                "TestScript-beta.json");
        assertThat(view.testScripts()).allSatisfy(t -> {
            assertThat(t.state()).isEqualTo("finished");
            assertThat(t.outcome()).isEqualTo("pass");
            assertThat(t.phases()).isNotEmpty();
            assertThat(t.servers()).containsExactly(server.baseUrl());
        });
        assertThat(view.report()).isTrue();
        assertThat(view.effectiveConfig()).isTrue();
        assertThat(server.requestLines()).containsExactly("POST /Patient", "POST /Patient");

        Path folder = workspace.resolve("runs").resolve(id);
        assertThat(folder.resolve("result.json")).isRegularFile();
        assertThat(folder.resolve("report.html")).isRegularFile();
        assertThat(folder.resolve("effective-config.yml")).isRegularFile();
        assertThat(runs.report(id)).contains("<html");
        assertThat(runs.effectiveConfig(id)).startsWith("# Written by the workbench");
        assertThat(events.getLast().type()).isEqualTo("run-finished");
        assertThat(runs.list()).extracting(RunSummary::id).containsExactly(id);
        assertThat(runs.list().getFirst()).satisfies(s -> {
            assertThat(s.state()).isEqualTo("finished");
            assertThat(s.outcome()).isEqualTo("pass");
        });
    }

    @Test
    void theEventsComeInOrderWithTheirSequenceNumberAndCounters() throws Exception {
        String id = runs.start(StartRun.of("s1")).id();

        List<RunEvent> events = follow(id);

        assertThat(events).extracting(RunEvent::sequence).containsExactlyElementsOf(
                LongStream.rangeClosed(1, events.size()).boxed().toList());
        assertThat(events.getFirst().type()).isEqualTo("run-started");
        assertThat(events.getLast().type()).isEqualTo("run-finished");
        assertThat(events).allSatisfy(e -> assertThat(e.run()).isEqualTo(id));
        for (int index = 1; index <= 2; index++) {
            int at = index;
            List<String> of = events.stream().filter(e -> e.index() != null && e.index() == at).map(RunEvent::type).toList();
            assertThat(of).first().isEqualTo("testscript-started");
            assertThat(of).last().isEqualTo("testscript-finished");
            assertThat(of).contains("action-finished");
        }
        RunEvent action = events.stream().filter(e -> e.type().equals("action-finished")).findFirst().orElseThrow();
        assertThat(action.kind()).isIn("operation", "assert");
        assertThat(action.phase()).isIn("setup", "test", "teardown");
        assertThat(action.outcome()).isEqualTo("pass");
        assertThat(events.getLast().counts()).isEqualTo(new RunCounts(2, 0, 2, 2, 0, 0, 0));
        assertThat(events.stream().filter(e -> e.type().equals("testscript-started")).findFirst().orElseThrow().counts())
                .satisfies(c -> {
                    assertThat(c.total()).isEqualTo(2);
                    assertThat(c.running()).isEqualTo(1);
                });
    }

    @Test
    @SuppressWarnings("try")
    void aClientThatReconnectsGetsWhatItMissedAndALateOneGetsEverything() throws Exception {
        String id = runs.start(StartRun.of("s1")).id();
        List<RunEvent> all = follow(id);

        List<RunEvent> missed = new CopyOnWriteArrayList<>();
        CountDownLatch caughtUp = new CountDownLatch(all.size() - 3);
        try (AutoCloseable ignored = runs.subscribe(id, 3, event -> {
            missed.add(event);
            caughtUp.countDown();
        })) {
            assertThat(caughtUp.await(WAIT_SECONDS, TimeUnit.SECONDS)).isTrue();
        }

        assertThat(missed).extracting(RunEvent::sequence).containsExactlyElementsOf(all.stream().skip(3)
                .map(RunEvent::sequence).toList());
    }

    @Test
    void theSelectionNarrowsARunAsOnTheCommandLine() throws Exception {
        StartRun request = StartRun.of("s1").selecting(List.of("*alpha*"), null);

        assertThat(runs.preview(request).testScripts()).extracting(ListedTestScript::file)
                .containsExactly("TestScript-alpha.json");
        RunView view = run(request);

        assertThat(view.counts().total()).isEqualTo(1);
        assertThat(view.testScripts()).extracting(TestScriptView::file).containsExactly("TestScript-alpha.json");
        assertThat(server.requestLines()).containsExactly("POST /Patient");
        assertThat(runs.effectiveConfig(view.id())).contains("select:", "- \"*alpha*\"");
    }

    @Test
    void aFailingAssertionIsAFailAndTheRunSaysSo() throws Exception {
        Samples.write(root.resolve("Test_Scripts"), "TestScript-wrong.json", Samples.containedTestScript("wrong")
                .replace("\"responseCode\":\"201\"", "\"responseCode\":\"200\""));

        RunView view = run(StartRun.of("s1").selecting(List.of("*wrong*"), null));

        assertThat(view.state()).isEqualTo("finished");
        assertThat(view.outcome()).isEqualTo("fail");
        assertThat(view.counts().fail()).isEqualTo(1);
        assertThat(view.testScripts().getFirst().phases().stream().flatMap(p -> p.actions().stream())
                .filter(a -> a.outcome().equals("fail"))).singleElement().satisfies(a -> {
            assertThat(a.kind()).isEqualTo("assert");
            assertThat(a.requestId()).isEqualTo("REQ-0001");
        });
    }

    @Test
    void anExchangeOfARunIsReadByItsRequestId() throws Exception {
        RunView view = run(StartRun.of("s1").selecting(List.of("*alpha*"), null));

        RawExchange exchange = runs.exchange(view.id(), "REQ-0001");

        assertThat(exchange.id()).isEqualTo("REQ-0001");
        assertThat(exchange.request()).startsWith("POST ").contains("Patient");
        assertThat(exchange.response()).contains("201");
        assertThatThrownBy(() -> runs.exchange(view.id(), "REQ-9999")).satisfies(e -> assertThat(kindOf(e))
                .isEqualTo(WorkbenchException.Kind.NOT_FOUND));
        assertThatThrownBy(() -> runs.exchange(view.id(), "../../x")).satisfies(e -> assertThat(kindOf(e))
                .isEqualTo(WorkbenchException.Kind.NOT_FOUND));
    }

    // ---- check

    @Test
    void aCheckSendsNothingAndNeedsNoServer() throws Exception {
        fixture.workbench.suites().create(new Suite("loose", "loose", "R4", List.of(), null, null));
        Samples.write(fixture.workbench.workspace().root().resolve("loose").resolve("Test_Scripts"), "TestScript-x.json",
                Samples.containedTestScript("x"));

        RunView view = run(StartRun.of("loose").inMode("check"));

        assertThat(view.id()).startsWith("check_");
        assertThat(view.mode()).isEqualTo("check");
        assertThat(view.state()).isEqualTo("finished");
        assertThat(view.outcome()).isEqualTo("pass");
        assertThat(server.requests()).isEmpty();
        assertThat(runs.effectiveConfig(view.id())).contains("--check").doesNotContain("fhir-server");
        assertThat(workspace.resolve("runs").resolve(view.id()).resolve("testreports")).doesNotExist();
    }

    @Test
    void suitesOnDifferentServersHaveOneEachAndTheRunHasNoServerOfItsOwn() {
        try (InMemoryFhirServer other = InMemoryFhirServer.start("4.0.1")) {
            fixture.workbench.servers().create(new ServerProfile("other", "Other", other.baseUrl(), Map.of(), null, "R4", null,
                    null));
            fixture.workbench.suites().create(new Suite("s2", "s2", "R4", List.of(), "other", null));
            Samples.write(fixture.workbench.workspace().root().resolve("s2").resolve("Test_Scripts"), "TestScript-c.json",
                    Samples.containedTestScript("c"));

            RunPreview preview = runs.preview(StartRun.of("s1", "s2"));

            assertThat(preview.problems()).isEmpty();
            assertThat(preview.suites()).extracting(PlannedSuite::server).containsExactly("local", "other");
            assertThat(preview.effectiveConfig()).doesNotContain("fhir-server: {}").contains(
                    "      fhir-server:\n        base-url: \"" + server.baseUrl() + "\"",
                    "      fhir-server:\n        base-url: \"" + other.baseUrl() + "\"");
            assertThat(preview.effectiveConfig().lines().filter(l -> l.startsWith("  fhir-server"))).isEmpty();
        }
    }

    // ---- one at a time, cancel

    @Test
    void aSecondRunWhileOneRunsIsRefusedAndCancelStopsTheFirst() throws Exception {
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        server.beforeAnswer(request -> {
            entered.countDown();
            try {
                release.await(WAIT_SECONDS, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });
        String id = runs.start(StartRun.of("s1")).id();
        assertThat(entered.await(WAIT_SECONDS, TimeUnit.SECONDS)).isTrue();

        assertThatThrownBy(() -> runs.start(StartRun.of("s1"))).satisfies(e -> {
            assertThat(kindOf(e)).isEqualTo(WorkbenchException.Kind.RUN_ACTIVE);
            assertThat(e.getMessage()).contains(id);
        });
        RunView running = runs.get(id);
        assertThat(running.state()).isEqualTo("running");
        assertThat(running.outcome()).isNull();
        assertThat(running.testScripts()).extracting(TestScriptView::state).containsExactly("running", "waiting");

        RunView stopping = runs.cancel(id);
        assertThat(stopping.state()).isEqualTo("stopping");
        release.countDown();
        List<RunEvent> events = follow(id);

        RunView stopped = runs.get(id);
        assertThat(events.getLast().type()).isEqualTo("run-stopped");
        assertThat(stopped.state()).isEqualTo("stopped");
        assertThat(stopped.outcome()).isEqualTo("error");
        assertThat(stopped.counts().pass()).isZero();
        assertThat(stopped.counts().total()).isEqualTo(2);
        assertThat(stopped.counts().finished()).isEqualTo(2);
        assertThat(stopped.report()).as("the reports are written whatever ends the run").isTrue();
        assertThat(runs.cancel(id).state()).as("cancelling a run that has ended changes nothing").isEqualTo("stopped");
        assertThat(run(StartRun.of("s1").selecting(List.of("*alpha*"), null)).state()).as("the next run is allowed")
                .isEqualTo("finished");
    }

    // ---- credentials

    @Test
    void aMissingEnvironmentVariableIsSaidBeforeAnythingStartsAndCanBeGivenForOneRun() throws Exception {
        fixture.workbench.servers().update("local", new ServerProfile("local", "Local", server.baseUrl(),
                Map.of("Authorization", "Bearer ${FHIR_TOKEN}"), null, "R4", null, null));

        RunPreview preview = runs.preview(StartRun.of("s1"));

        assertThat(preview.ready()).isFalse();
        assertThat(preview.missingEnvironment()).containsExactly("FHIR_TOKEN");
        assertThat(preview.problems()).singleElement().asString().contains("FHIR_TOKEN is not set", "'local'");
        assertThat(preview.effectiveConfig()).contains("Bearer ${FHIR_TOKEN}");
        assertThatThrownBy(() -> runs.start(StartRun.of("s1"))).satisfies(e -> assertThat(kindOf(e))
                .isEqualTo(WorkbenchException.Kind.VALIDATION));
        assertThat(server.requests()).isEmpty();

        String secret = "s3cret-value-for-this-run";
        StartRun given = StartRun.of("s1").withSecrets(Map.of("FHIR_TOKEN", secret));
        assertThat(runs.preview(given).ready()).isTrue();
        assertThat(given.toString()).doesNotContain(secret).contains("FHIR_TOKEN");
        RunView view = run(given);

        assertThat(view.outcome()).isEqualTo("pass");
        assertThat(server.requests()).allSatisfy(r -> assertThat(r.header("Authorization")).isEqualTo("Bearer " + secret));
        assertThat(runs.effectiveConfig(view.id())).contains("Bearer ${FHIR_TOKEN}").doesNotContain(secret);
        assertThat(everythingWritten()).as("a secret given for one run is written nowhere").noneMatch(t -> t.contains(secret));
        assertThat(fixture.workbench.workspace().folder().resolve("workbench.yml")).satisfies(f -> {
            assertThat(f).isRegularFile();
            assertThat(read(f)).doesNotContain(secret);
        });
    }

    @Test
    void theEnvironmentIsUsedAndAValueGivenForTheRunWinsOverIt() throws Exception {
        fixture.workbench.servers().update("local", new ServerProfile("local", "Local", server.baseUrl(),
                Map.of("Authorization", "Bearer ${FHIR_TOKEN}"), null, "R4", null, null));
        fixture.environment.put("FHIR_TOKEN", "from-the-environment");

        assertThat(run(StartRun.of("s1").selecting(List.of("*alpha*"), null)).outcome()).isEqualTo("pass");
        assertThat(run(StartRun.of("s1").selecting(List.of("*beta*"), null).withSecrets(Map.of("FHIR_TOKEN", "typed-in")))
                .outcome()).isEqualTo("pass");

        assertThat(server.requests()).extracting(r -> r.header("Authorization")).containsExactly(
                "Bearer from-the-environment", "Bearer typed-in");
    }

    @Test
    void oauth2IsResolvedAsAReferenceToo() {
        fixture.workbench.servers().update("local", new ServerProfile("local", "Local", server.baseUrl(), Map.of(),
                new OAuth2Profile("http://127.0.0.1:1/token", "client-1", "${OAUTH_SECRET}", "system/*.rs", "BASIC"), "R4",
                null, null));

        RunPreview preview = runs.preview(StartRun.of("s1"));

        assertThat(preview.missingEnvironment()).containsExactly("OAUTH_SECRET");
        assertThat(preview.effectiveConfig()).contains("client-secret: \"${OAUTH_SECRET}\"", "client-id: \"client-1\"",
                "client-authentication: \"basic\"");
        assertThat(runs.preview(StartRun.of("s1").withSecrets(Map.of("not a name", "x"))).problems())
                .anyMatch(p -> p.contains("'not a name' is no environment variable name"));
    }

    // ---- history

    @Test
    void theHistoryIsTheFoldersOfTheRunsWhoeverMadeThemAndTheyReadAfterARestart() throws Exception {
        RunView first = run(StartRun.of("s1").selecting(List.of("*alpha*"), null));
        RunView second = run(StartRun.of("s1").selecting(List.of("*beta*"), null));
        Path runsFolder = workspace.resolve("runs");
        // what a command line left there, one that did not end, and things that are no run
        Path external = Files.createDirectories(runsFolder.resolve("run_2020-01-02_03-04-05-006"));
        Files.writeString(external.resolve("result.json"), """
                {"runId":"run_2020-01-02_03-04-05-006","started":"2020-01-02T02:04:05.006Z","durationMs":1500,
                 "outcome":"FAIL","testScripts":[{"index":1,"suite":"cli","name":"X","url":null,"source":"/tmp/x/TestScript-x.json",
                  "fhirVersion":"R4","outcome":"FAIL","durationMs":1200,"fhirServers":["http://example.org/fhir"],
                  "phases":[{"kind":"TEST","name":"t1","outcome":"FAIL","durationMs":900,"assertionCount":1,
                   "messages":["was 404","Stopped before the next action","WARNING: content ignored"],
                   "actions":[{"kind":"assert","description":"status is 200","outcome":"FAIL","message":"was 404",
                    "warning":false,"requestId":"REQ-0001"}]}]}]}""");
        Files.createDirectories(runsFolder.resolve("check_2020-01-02_03-04-06-007"));
        Files.createDirectories(runsFolder.resolve("notes"));
        Files.writeString(runsFolder.resolve("run_2020-01-02_03-04-07-008"), "a file, not a folder");

        List<RunSummary> history = runs.list();

        assertThat(history).extracting(RunSummary::id).containsExactly(second.id(), first.id(),
                "check_2020-01-02_03-04-06-007", "run_2020-01-02_03-04-05-006");
        assertThat(history.get(2)).satisfies(s -> {
            assertThat(s.state()).isEqualTo("incomplete");
            assertThat(s.mode()).isEqualTo("check");
            assertThat(s.outcome()).isNull();
        });
        RunView cli = runs.get("run_2020-01-02_03-04-05-006");
        assertThat(cli.state()).isEqualTo("finished");
        assertThat(cli.outcome()).isEqualTo("fail");
        assertThat(cli.durationMs()).isEqualTo(1500L);
        assertThat(cli.suites()).containsExactly("cli");
        assertThat(cli.servers()).containsExactly("http://example.org/fhir");
        assertThat(cli.testScripts().getFirst().file()).isEqualTo("TestScript-x.json");
        assertThat(cli.testScripts().getFirst().url()).isNull();
        assertThat(cli.testScripts().getFirst().phases().getFirst().messages())
                .as("a run of an older version: texts, those of the actions among them").containsExactly(
                        new PhaseMessageView("Stopped before the next action", false, null, null),
                        new PhaseMessageView("content ignored", true, null, null));
        assertThat(cli.testScripts().getFirst().phases().getFirst().actions().getFirst()).satisfies(a -> {
            assertThat(a.description()).isEqualTo("status is 200");
            assertThat(a.message()).isEqualTo("was 404");
            assertThat(a.requestId()).isEqualTo("REQ-0001");
        });
        assertThat(cli.report()).isFalse();
        assertThatThrownBy(() -> runs.report("run_2020-01-02_03-04-05-006")).satisfies(e -> assertThat(kindOf(e))
                .isEqualTo(WorkbenchException.Kind.NOT_FOUND));

        try (WorkbenchFixture restarted = new WorkbenchFixture(workspace, cache, ValidatorBackends.of(ValidationConfig
                .disabled()), new Ticking())) {
            RunView reread = restarted.workbench.runs().get(first.id());
            assertThat(reread.state()).isEqualTo("finished");
            assertThat(reread.outcome()).isEqualTo(first.outcome());
            assertThat(reread.counts()).isEqualTo(first.counts());
            assertThat(reread.testScripts()).isEqualTo(first.testScripts());
            assertThat(reread.startedAt()).isEqualTo(first.startedAt());
            assertThat(reread.report()).isTrue();
            assertThatThrownBy(() -> restarted.workbench.runs().subscribe(first.id(), 0, e -> {
            })).satisfies(e -> assertThat(kindOf(e)).isEqualTo(WorkbenchException.Kind.NOT_FOUND));
        }
    }

    @Test
    void aRunIdIsOnlyTheNameOfAFolderOfTheRunsAndALinkIsNotFollowed() throws IOException {
        Path outside = Files.createDirectories(workspace.resolve("outside"));
        Files.writeString(outside.resolve("report.html"), "secret");
        Files.createDirectories(workspace.resolve("runs"));
        Files.createSymbolicLink(workspace.resolve("runs").resolve("run_2020-01-02_03-04-05-006"), outside);

        for (String id : List.of("..", "../outside", "run_x", "run_2020-01-02_03-04-05-006", "run_2020-01-02_03-04-05-007/..",
                "", " ", "RUN_2020-01-02_03-04-05-006")) {
            assertThatThrownBy(() -> runs.get(id)).as(id).satisfies(e -> assertThat(kindOf(e))
                    .isEqualTo(WorkbenchException.Kind.NOT_FOUND));
            assertThatThrownBy(() -> runs.report(id)).as(id).satisfies(e -> assertThat(kindOf(e))
                    .isEqualTo(WorkbenchException.Kind.NOT_FOUND));
            assertThatThrownBy(() -> runs.exchange(id, "REQ-0001")).as(id).satisfies(e -> assertThat(kindOf(e))
                    .isEqualTo(WorkbenchException.Kind.NOT_FOUND));
        }
        assertThat(runs.list()).isEmpty();
    }

    // ---- helpers

    private List<String> everythingWritten() throws IOException {
        List<String> texts = new ArrayList<>();
        try (Stream<Path> files = Files.walk(workspace)) {
            for (Path file : files.filter(Files::isRegularFile).toList()) {
                texts.add(read(file));
            }
        }
        return texts;
    }

    private static String read(Path file) {
        try {
            return new String(Files.readAllBytes(file), StandardCharsets.ISO_8859_1);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
