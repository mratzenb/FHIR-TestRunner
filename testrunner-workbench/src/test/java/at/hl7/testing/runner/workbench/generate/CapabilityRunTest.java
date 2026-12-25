package at.hl7.testing.runner.workbench.generate;

import at.hl7.testing.runner.testsupport.InMemoryFhirServer;
import at.hl7.testing.runner.workbench.Samples;
import at.hl7.testing.runner.workbench.WorkbenchFixture;
import at.hl7.testing.runner.workbench.common.WorkbenchException;
import at.hl7.testing.runner.workbench.explore.ExploreRequest;
import at.hl7.testing.runner.workbench.run.RunEvent;
import at.hl7.testing.runner.workbench.run.RunView;
import at.hl7.testing.runner.workbench.run.StartRun;
import at.hl7.testing.runner.workbench.run.TestScriptView;
import at.hl7.testing.runner.workbench.validate.StubBackends;
import at.hl7.testing.runner.workbench.workspace.ServerProfile;
import at.hl7.testing.runner.workbench.workspace.Suite;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BooleanSupplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The generator of a CapabilityStatement end to end (ADR-0028 P4): the explorer reads {@code GET /metadata}, the exchange is the
 * target, the draft is saved to a suite that has Example Instances, and the TestScripts that were written – which no one has
 * looked at – <b>run green against the server whose statement they came from</b>. That is the proof that a generated TestScript
 * means what the generator said: the runner, not a reading of the file, decides.
 */
class CapabilityRunTest {

    static final String PATIENT = "{\"resourceType\":\"Patient\",\"id\":\"pat-1\",\"name\":[{\"family\":\"Muster\"}]}";

    @TempDir
    Path workspace;
    @TempDir
    Path cache;
    WorkbenchFixture fixture;
    InMemoryFhirServer server;
    Path suite;

    /** A clock that moves with every reading: the folder of a run is named after its start. */
    static final class Ticking extends Clock {

        private final AtomicLong seconds = new AtomicLong(Instant.parse("2026-12-24T10:00:00Z").getEpochSecond());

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
        fixture = new WorkbenchFixture(workspace, cache, new StubBackends(), new Ticking());
        server = InMemoryFhirServer.start("4.0.1");
        fixture.workbench.servers().create(new ServerProfile("local", "Local", server.baseUrl(), Map.of(), null, "R4", null,
                null));
        fixture.workbench.suites().create(new Suite("s1", "s1", "R4", List.of(), "local", null));
        suite = fixture.workbench.workspace().root().resolve("s1");
        Samples.write(suite.resolve("Example_Instances"), "Patient-pat-1.json", PATIENT);
        Samples.write(suite.resolve("Example_Instances"), "Organization-org-1.json", Samples.ORGANIZATION);
    }

    @AfterEach
    void stop() {
        fixture.close();
        server.close();
    }

    private static void until(BooleanSupplier condition) {
        long deadline = System.nanoTime() + Duration.ofSeconds(30).toNanos();
        while (!condition.getAsBoolean()) {
            if (System.nanoTime() > deadline) {
                throw new AssertionError("Did not happen within 30 s");
            }
            try {
                Thread.sleep(10);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new AssertionError(e);
            }
        }
    }

    private RunView run() throws Exception {
        String id = fixture.workbench.runs().start(StartRun.of("s1")).id();
        List<RunEvent> events = new CopyOnWriteArrayList<>();
        CountDownLatch last = new CountDownLatch(1);
        try (AutoCloseable subscription = fixture.workbench.runs().subscribe(id, 0, event -> {
            events.add(event);
            if (event.endsStream()) {
                last.countDown();
            }
        })) {
            assertThat(last.await(30, TimeUnit.SECONDS)).as("the run ends").isTrue();
            assertThat(subscription).isNotNull();
        }
        return fixture.workbench.runs().get(id);
    }

    @Test
    void theTestScriptsWrittenFromTheStatementOfAServerRunGreenAgainstThatServer() throws Exception {
        String exchange = fixture.workbench.explorer().send(new ExploreRequest("local", "GET", "metadata", null, null, null))
                .id();
        int before = server.requestLines().size();

        GenerationView started = fixture.workbench.generations().start(new StartGeneration("capability", "s1", "R4",
                new TargetSpec("capability-statement", null, null, List.of(exchange)), Map.of(), null));
        until(() -> !fixture.workbench.generations().get(started.id()).state().equals("running"));
        GenerationView ended = fixture.workbench.generations().get(started.id());
        assertThat(ended.state()).as(String.valueOf(ended.error())).isEqualTo("finished");
        DraftView draft = fixture.workbench.drafts().get(ended.draftId(), false);
        assertThat(draft.target()).isEqualTo("a CapabilityStatement");
        assertThat(draft.artifacts()).extracting(ArtifactView::name).containsExactly("TestScript-capability-patient.json",
                "TestScript-capability-organization.json", "TestScript-capability-server.json");
        assertThat(draft.artifacts()).allSatisfy(a -> assertThat(a.savable()).as(a.name() + " " + a.reasons()).isTrue());

        fixture.workbench.drafts().save(draft.id(), SaveDraft.asIs());
        RunView view = run();

        assertThat(view.testScripts()).extracting(TestScriptView::outcome).as(view.testScripts().toString())
                .containsOnly("pass");
        assertThat(view.testScripts()).hasSize(3);
        assertThat(view.outcome()).isEqualTo("pass");
        List<String> lines = server.requestLines().subList(before, server.requestLines().size());
        assertThat(lines).contains("GET /metadata", "GET /Patient", "GET /Patient/_history", "GET /Organization",
                "GET /Organization/_history");
        assertThat(lines).anyMatch(l -> l.startsWith("POST /Patient")).anyMatch(l -> l.startsWith("PUT /Patient/"))
                .anyMatch(l -> l.startsWith("DELETE /Patient/")).anyMatch(l -> l.matches("GET /Patient/\\d+/_history/\\d+"))
                .anyMatch(l -> l.matches("GET /Patient/\\d+/_history"));
        assertThat(lines.stream().filter(l -> l.startsWith("POST /Patient")).count())
                .as("one to create the instance, one for the test of create").isEqualTo(2);
        assertThat(lines.stream().filter(l -> l.startsWith("DELETE /Patient/")).count())
                .as("the test of delete, and the instance when the TestScript is done").isEqualTo(2);
    }

    @Test
    void aStatementTheAuthorPastesIsTheSameTargetAsOneTheExplorerRead() {
        String statement = "{\"resourceType\":\"CapabilityStatement\",\"rest\":[{\"mode\":\"server\",\"resource\":["
                + "{\"type\":\"Patient\",\"interaction\":[{\"code\":\"search-type\"}]}]}]}";

        GenerationView started = fixture.workbench.generations().start(new StartGeneration("capability", "s1", "R4",
                new TargetSpec("capability-statement", null, statement, List.of()), Map.of("resourceTypes", "Patient"), null));
        until(() -> !fixture.workbench.generations().get(started.id()).state().equals("running"));

        assertThat(fixture.workbench.generations().get(started.id()).state()).isEqualTo("finished");
        assertThat(fixture.workbench.drafts().get(fixture.workbench.generations().get(started.id()).draftId(), false)
                .artifacts()).extracting(ArtifactView::name).containsExactly("TestScript-capability-patient.json");
    }

    @Test
    void aCapabilityStatementIsGivenAsTextOrAsTheOneExchangeThatReadItAndNothingElseNotAUrl() {
        assertThatThrownBy(() -> fixture.workbench.generations().start(new StartGeneration("capability", "s1", "R4",
                new TargetSpec("capability-statement", "http://server/fhir/metadata", null, List.of()), Map.of(), null)))
                .isInstanceOf(WorkbenchException.class).satisfies(e -> assertThat(((WorkbenchException) e).kind())
                        .isEqualTo(WorkbenchException.Kind.VALIDATION))
                .hasMessageContaining("as its text, or as the one exchange of the explorer");
        assertThatThrownBy(() -> fixture.workbench.generations().start(new StartGeneration("capability", "s1", "R4",
                new TargetSpec("capability-statement", null, null, List.of("REQ-0099")), Map.of(), null)))
                .satisfies(e -> assertThat(((WorkbenchException) e).kind()).isEqualTo(WorkbenchException.Kind.NOT_FOUND));
    }
}
