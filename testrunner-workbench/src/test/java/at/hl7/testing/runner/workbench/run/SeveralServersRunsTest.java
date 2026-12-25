package at.hl7.testing.runner.workbench.run;

import at.hl7.testing.runner.testsupport.InMemoryFhirServer;
import at.hl7.testing.runner.workbench.Samples;
import at.hl7.testing.runner.workbench.WorkbenchFixture;
import at.hl7.testing.runner.workbench.validate.StubBackends;
import at.hl7.testing.runner.workbench.workspace.ServerProfile;
import at.hl7.testing.runner.workbench.workspace.Suite;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The mapping of the destinations of a TestScript to servers (ADR-0019, ADR-0028 P4): a suite maps {@code
 * TestScript.destination} indexes to server profiles, a run sends each request to the server of its destination, the effective
 * configuration says so as {@code fhir-servers}, and what would make a run report a {@code Load} error is said before it starts.
 */
class SeveralServersRunsTest {

    @TempDir
    Path workspace;
    @TempDir
    Path cache;
    WorkbenchFixture fixture;
    InMemoryFhirServer first;
    InMemoryFhirServer second;
    Runs runs;
    Path scripts;

    @BeforeEach
    void start() {
        fixture = new WorkbenchFixture(workspace, cache, new StubBackends(), new RunsTest.Ticking());
        first = InMemoryFhirServer.start("4.0.1");
        second = InMemoryFhirServer.start("4.0.1");
        runs = fixture.workbench.runs();
        fixture.workbench.servers().create(profile("first", first));
        fixture.workbench.servers().create(profile("second", second));
        scripts = fixture.workbench.workspace().root().resolve("multi").resolve("Test_Scripts");
        Samples.write(scripts, "TestScript-both.json", Samples.twoServersTestScript("both"));
    }

    @AfterEach
    void stop() {
        fixture.close();
        first.close();
        second.close();
    }

    private static ServerProfile profile(String id, InMemoryFhirServer server) {
        return new ServerProfile(id, id, server.baseUrl(), Map.of(), null, "R4", null, null);
    }

    private void suite(Map<Integer, String> destinations, String server) {
        fixture.workbench.suites().create(new Suite("multi", "multi", "R4", List.of(), server, null, destinations));
    }

    private RunView run(StartRun request) throws Exception {
        String id = runs.start(request).id();
        CountDownLatch last = new CountDownLatch(1);
        List<RunEvent> events = new CopyOnWriteArrayList<>();
        try (AutoCloseable subscription = runs.subscribe(id, 0, event -> {
            events.add(event);
            if (event.endsStream()) {
                last.countDown();
            }
        })) {
            assertThat(last.await(RunsTest.WAIT_SECONDS, TimeUnit.SECONDS)).as("the run ends").isTrue();
            assertThat(subscription).isNotNull();
        }
        return runs.get(id);
    }

    @Test
    void aRunSendsEachRequestToTheServerOfItsDestinationAndSaysWhichServersItUsed() throws Exception {
        suite(Map.of(1, "first", 2, "second"), null);

        RunPreview preview = runs.preview(StartRun.of("multi"));
        RunView view = run(StartRun.of("multi"));

        assertThat(preview.problems()).isEmpty();
        assertThat(preview.warnings()).noneMatch(w -> w.contains("not mapped"));
        assertThat(preview.suites().getFirst().server()).as("the suite has no server of its own").isNull();
        assertThat(preview.suites().getFirst().destinations()).containsExactly(
                new PlannedDestination(1, "first", first.baseUrl()), new PlannedDestination(2, "second", second.baseUrl()));
        assertThat(preview.testScripts().getFirst().destinations()).containsExactly(1, 2);
        assertThat(view.outcome()).isEqualTo("pass");
        assertThat(first.requestLines()).containsExactly("GET /metadata");
        assertThat(second.requestLines()).containsExactly("GET /metadata");
        assertThat(view.servers()).containsExactly(first.baseUrl(), second.baseUrl());
        assertThat(view.testScripts().getFirst().servers()).containsExactly(first.baseUrl(), second.baseUrl());
    }

    @Test
    void theEffectiveConfigurationHasTheMappingWithTheIndexesQuotedForSpringsYamlLoader() throws Exception {
        suite(Map.of(1, "first", 2, "second"), "first");

        String id = run(StartRun.of("multi")).id();

        String text = runs.effectiveConfig(id);
        assertThat(text).contains("fhir-servers:", "        \"1\":\n          base-url: \"" + first.baseUrl() + "\"",
                "        \"2\":\n          base-url: \"" + second.baseUrl() + "\"");
        assertThat(text.indexOf("fhir-server:")).as("the suite's own server comes first").isLessThan(text.indexOf("fhir-servers:"));
    }

    @Test
    void aTestScriptForSeveralServersWhoseDestinationIsNotMappedIsSaidBeforeTheRunAndIsAnErrorInIt() throws Exception {
        suite(Map.of(1, "first"), "first");

        RunPreview preview = runs.preview(StartRun.of("multi"));
        RunView view = run(StartRun.of("multi"));

        assertThat(preview.problems()).as("a warning: the other TestScripts would run").isEmpty();
        assertThat(preview.warnings()).filteredOn(w -> w.contains("not mapped")).singleElement()
                .satisfies(w -> assertThat(w).contains("TestScript-both.json", "addresses 2 servers (destinations [1, 2])",
                        "destination [2] is not mapped", "Map it in the suite"));
        assertThat(view.outcome()).isEqualTo("error");
        assertThat(first.requests()).as("nothing is sent: a suite's server is no fallback for several servers").isEmpty();
        assertThat(second.requests()).isEmpty();
    }

    @Test
    void whatTheSelectionLeavesOutIsNotWarnedAbout() {
        suite(Map.of(1, "first"), "first");
        Samples.write(scripts, "TestScript-single.json", Samples.containedTestScript("single"));

        RunPreview preview = runs.preview(StartRun.of("multi").selecting(List.of("*single*"), null));

        assertThat(preview.warnings()).noneMatch(w -> w.contains("not mapped"));
    }

    @Test
    void aSuiteThatOnlyMapsDestinationsNeedsNoServerOfItsOwnButSaysWhatThatMeans() {
        suite(Map.of(1, "first", 2, "second"), null);

        RunPreview preview = runs.preview(StartRun.of("multi"));

        assertThat(preview.problems()).isEmpty();
        assertThat(preview.warnings()).anyMatch(w -> w.contains("has no server of its own")
                && w.contains("is skipped unless its destination") && w.contains("[1, 2]"));
    }

    @Test
    void aSuiteWithoutAnyServerStillHasNoServer() {
        suite(Map.of(), null);

        assertThat(runs.preview(StartRun.of("multi")).problems()).containsExactly("The suite 'multi' has no server: bind one"
                + " to the suite, or choose one for the run");
    }

    @Test
    void theServerChosenForTheRunDoesNotReplaceTheMapping() {
        suite(Map.of(1, "first", 2, "second"), null);

        RunPreview preview = runs.preview(StartRun.of("multi").onServer("first"));

        assertThat(preview.problems()).isEmpty();
        assertThat(preview.warnings()).anyMatch(w -> w.contains("maps the destinations [1, 2] to servers")
                && w.contains("does not replace them"));
    }

    @Test
    void aCheckSendsNothingAndLeavesTheMappingOutLikeTheServer() throws Exception {
        suite(Map.of(1, "first"), null);

        RunPreview preview = runs.preview(StartRun.of("multi").inMode("check"));
        RunView view = run(StartRun.of("multi").inMode("check"));

        assertThat(preview.problems()).isEmpty();
        assertThat(preview.warnings()).noneMatch(w -> w.contains("not mapped"));
        assertThat(preview.suites().getFirst().destinations()).isEmpty();
        assertThat(preview.effectiveConfig()).doesNotContain("fhir-servers");
        assertThat(view.outcome()).isEqualTo("pass");
        assertThat(first.requests()).isEmpty();
    }
}
