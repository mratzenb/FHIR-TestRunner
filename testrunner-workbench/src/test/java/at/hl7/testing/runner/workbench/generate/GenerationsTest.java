package at.hl7.testing.runner.workbench.generate;

import at.hl7.testing.runner.core.model.ContentFormat;
import at.hl7.testing.runner.core.model.FhirVersion;
import at.hl7.testing.runner.testsupport.InMemoryFhirServer;
import at.hl7.testing.runner.testsupport.InMemoryFhirServer.Answer;
import at.hl7.testing.runner.workbench.Samples;
import at.hl7.testing.runner.workbench.WorkbenchFixture;
import at.hl7.testing.runner.workbench.author.CheckTestScript;
import at.hl7.testing.runner.workbench.common.WorkbenchException;
import at.hl7.testing.runner.workbench.explore.ExploreRequest;
import at.hl7.testing.runner.workbench.generator.Artifact;
import at.hl7.testing.runner.workbench.generator.FakeGenerator;
import at.hl7.testing.runner.workbench.generator.GenerationContext;
import at.hl7.testing.runner.workbench.generator.GenerationRequest;
import at.hl7.testing.runner.workbench.generator.GenerationResult;
import at.hl7.testing.runner.workbench.generator.Generator;
import at.hl7.testing.runner.workbench.generator.GeneratorInfo;
import at.hl7.testing.runner.workbench.validate.StubBackends;
import at.hl7.testing.runner.workbench.workspace.IgEntry;
import at.hl7.testing.runner.workbench.workspace.IgSource;
import at.hl7.testing.runner.workbench.workspace.ServerProfile;
import at.hl7.testing.runner.workbench.workspace.Suite;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Generation as long-running work (ADR-0030, ADR-0037): a handle with progress, events and cancel; one at a time; bounded by a
 * time and by the number and size of what comes back; given no credential and throwing away a result that contains one – with
 * a fake generator, and with the exchange generator end to end from a request to a file in the suite.
 */
class GenerationsTest {

    /** A generator that is not local, i.e. off until it is turned on. */
    static final class RemoteFake implements Generator {
        private final FakeGenerator delegate = new FakeGenerator();

        @Override
        public GeneratorInfo info() {
            GeneratorInfo info = delegate.info();
            return new GeneratorInfo("remote-fake", "Remote fake", info.description(), info.version(), info.accepts(),
                    info.versions(), info.options(), false, false);
        }

        @Override
        public GenerationResult generate(GenerationRequest request, GenerationContext context) {
            return delegate.generate(request, context);
        }
    }

    /** A generator that ignores the limits and puts what it is told to into its result. */
    static final class Greedy implements Generator {
        final String leak;

        Greedy(String leak) {
            this.leak = leak;
        }

        @Override
        public GeneratorInfo info() {
            GeneratorInfo info = new FakeGenerator().info();
            return new GeneratorInfo("greedy", "Greedy", info.description(), "1", info.accepts(), info.versions(),
                    List.of(), true, true);
        }

        @Override
        public GenerationResult generate(GenerationRequest request, GenerationContext context) {
            List<Artifact> artifacts = new ArrayList<>();
            for (int i = 1; i <= 3; i++) {
                artifacts.add(Artifact.fixture("f" + i, "Patient-greedy-" + i + ".json", FhirVersion.R4, ContentFormat.JSON,
                        "{\"resourceType\":\"Patient\",\"id\":\"g" + i + "\"" + (leak == null ? "" : ",\"note\":\"" + leak
                                + "\"") + "}", List.of()));
            }
            return new GenerationResult(artifacts, List.of());
        }
    }

    @TempDir
    Path workspace;
    @TempDir
    Path cache;
    StubBackends backends = new StubBackends();
    WorkbenchFixture fixture;
    Generations generations;

    void start(GenerationSettings settings, Generator... adapters) {
        fixture = new WorkbenchFixture(workspace, cache, backends, List.of(adapters), settings);
        generations = fixture.workbench.generations();
        if (fixture.workbench.suites().list().stream().noneMatch(suite -> suite.name().equals("s1"))) {
            fixture.workbench.suites().create(new Suite("s1", "s1", "R4", List.of(), null, null));
        }
    }

    @BeforeEach
    void defaults() {
        start(GenerationSettings.defaults(), new FakeGenerator(), new RemoteFake());
    }

    @AfterEach
    void stop() {
        fixture.close();
    }

    static StartGeneration fake(Map<String, String> options) {
        return new StartGeneration("fake", "s1", "R4", new TargetSpec("resource-type", "Patient", List.of()), options, 7L);
    }

    GenerationView await(String id) {
        awaitUntil(() -> !generations.get(id).state().equals("running"));
        return generations.get(id);
    }

    static void awaitUntil(BooleanSupplier condition) {
        long deadline = System.nanoTime() + Duration.ofSeconds(10).toNanos();
        while (!condition.getAsBoolean()) {
            if (System.nanoTime() > deadline) {
                throw new AssertionError("Did not happen within 10 s");
            }
            try {
                Thread.sleep(10);
            } catch (InterruptedException e) {
                throw new AssertionError(e);
            }
        }
    }

    static WorkbenchException.Kind kindOf(Throwable e) {
        return ((WorkbenchException) e).kind();
    }

    // ---- a generation

    @Test
    void aGenerationReturnsAtOnceAndEndsWithADraftHoldingTheResult() {
        GenerationView started = generations.start(fake(Map.of("count", "2")));

        assertThat(started.id()).isEqualTo("g-1");
        assertThat(started.generator()).isEqualTo("fake");

        GenerationView ended = await(started.id());

        assertThat(ended.state()).isEqualTo("finished");
        assertThat(ended.fraction()).isEqualTo(1.0);
        assertThat(ended.draftId()).isNotNull();
        assertThat(ended.progress()).contains("Done");
        DraftView draft = fixture.workbench.drafts().get(ended.draftId(), false);
        assertThat(draft.generator()).isEqualTo("fake");
        assertThat(draft.options()).containsEntry("count", "2");
        assertThat(draft.seed()).isEqualTo(7L);
        assertThat(draft.target()).isEqualTo("resource-type Patient");
        assertThat(draft.artifacts()).hasSize(3);
    }

    @Test
    void theEventsAreTheProgressOfTheGenerationAndAClientThatReconnectsGetsWhatItMissed() throws Exception {
        GenerationView started = generations.start(fake(Map.of()));

        List<GenerationEvent> all = follow(started.id(), 0);
        List<GenerationEvent> missed = follow(started.id(), 2);

        assertThat(all).extracting(GenerationEvent::type).startsWith("generation-started").endsWith("generation-finished");
        assertThat(all).extracting(GenerationEvent::sequence).isSorted().first().isEqualTo(1L);
        assertThat(all.getLast().draftId()).isNotNull();
        assertThat(missed).hasSize(all.size() - 2).first().satisfies(e -> assertThat(e.sequence()).isEqualTo(3));
    }

    @Test
    void anEventIsDeliveredToASubscriberWhileTheGenerationRuns() throws Exception {
        GenerationView started = generations.start(fake(Map.of("delayMillis", "150")));

        List<GenerationEvent> events = follow(started.id(), 0);

        assertThat(events).extracting(GenerationEvent::type).contains("generation-progress").endsWith("generation-finished");
    }

    /** Follows a generation to its last event; the events after {@code afterSequence}, in order. */
    @SuppressWarnings("try")
    private List<GenerationEvent> follow(String id, long afterSequence) throws Exception {
        List<GenerationEvent> events = new CopyOnWriteArrayList<>();
        CountDownLatch last = new CountDownLatch(1);
        try (AutoCloseable subscription = generations.subscribe(id, afterSequence, event -> {
            events.add(event);
            if (event.endsStream()) {
                last.countDown();
            }
        })) {
            assertThat(last.await(30, TimeUnit.SECONDS)).as("the generation ends").isTrue();
        }
        return events;
    }

    // ---- the request

    @Test
    void aRequestTheGeneratorDoesNotAcceptIsRefusedWithEveryReasonAndNothingStarts() {
        assertThatThrownBy(() -> generations.start(new StartGeneration("fake", "s1", "R4", new TargetSpec("exchange", null,
                List.of("REQ-0001")), Map.of("count", "many", "nope", "x"), null))).isInstanceOfSatisfying(
                WorkbenchException.class, e -> {
                    assertThat(e.kind()).isEqualTo(WorkbenchException.Kind.VALIDATION);
                    assertThat(e.problems()).anyMatch(p -> p.contains("takes [resource-type], not exchange"))
                            .anyMatch(p -> p.contains("The option 'count' is a whole number"))
                            .anyMatch(p -> p.contains("has no option 'nope'"));
                });
        assertThat(generations.list()).isEmpty();
    }

    @Test
    void aGeneratorThatDoesNotExistAndAnIgThatCannotBeResolvedAreSaid() {
        assertThatThrownBy(() -> generations.start(new StartGeneration("nope", "s1", null, new TargetSpec("resource-type",
                "Patient", null), null, null))).satisfies(e -> assertThat(kindOf(e))
                .isEqualTo(WorkbenchException.Kind.GENERATOR_FAILED)).hasMessageContaining("There is no generator 'nope'");
        fixture.workbench.igs().create(new IgEntry("missing", "Missing",
                IgSource.ofPackage("no.such.ig#9.9.9"), null, null));
        fixture.workbench.suites().create(new Suite("broken", "broken", "R4", List.of("missing"), null, null));

        assertThatThrownBy(() -> generations.start(new StartGeneration("fake", "broken", null, new TargetSpec(
                "resource-type", "Patient", null), null, null))).satisfies(e -> assertThat(kindOf(e))
                .isEqualTo(WorkbenchException.Kind.IG_UNRESOLVABLE)).hasMessageContaining("not run with fewer");
    }

    @Test
    void theVersionIsTheSuitesPinOrTheNewestTheGeneratorAndTheWorkbenchShare() {
        GenerationView pinned = generations.start(new StartGeneration("fake", "s1", null, new TargetSpec("resource-type",
                "Patient", null), null, null));
        await(pinned.id());
        fixture.workbench.suites().create(new Suite("auto", "auto", "AUTO", List.of(), null, null));
        GenerationView newest = generations.start(new StartGeneration("fake", "auto", null, new TargetSpec("resource-type",
                "Patient", null), null, null));
        await(newest.id());

        assertThat(fixture.workbench.drafts().get(generations.get(pinned.id()).draftId(), false).version()).isEqualTo("R4");
        assertThat(fixture.workbench.drafts().get(generations.get(newest.id()).draftId(), false).version()).isEqualTo("R5");
        assertThatThrownBy(() -> generations.start(new StartGeneration("fake", "s1", "R6", new TargetSpec("resource-type",
                "Patient", null), null, null))).hasMessageContaining("not for FHIR R6");
    }

    // ---- one at a time, cancel, limits

    @Test
    void oneGenerationAtATimeAndACancelledOneFreesTheWay() {
        GenerationView slow = generations.start(fake(Map.of("delayMillis", "10000")));

        assertThatThrownBy(() -> generations.start(fake(Map.of()))).satisfies(e -> assertThat(kindOf(e))
                .isEqualTo(WorkbenchException.Kind.GENERATION_ACTIVE));

        GenerationView cancelled = generations.cancel(slow.id());

        assertThat(cancelled.state()).isEqualTo("cancelled");
        assertThat(await(slow.id()).draftId()).isNull();
        assertThat(await(generations.start(fake(Map.of())).id()).state()).isEqualTo("finished");
        assertThat(fixture.workbench.drafts().list(null)).as("only the second made a draft").hasSize(1);
    }

    @Test
    void cancellingAnEndedGenerationChangesNothing() {
        GenerationView done = await(generations.start(fake(Map.of())).id());

        assertThat(generations.cancel(done.id()).state()).isEqualTo("finished");
    }

    @Test
    void aGeneratorThatDoesNotReturnGivesAProblemNotAHungRequest() {
        fixture.close();
        start(new GenerationSettings(Duration.ofMillis(300), 0, 0, null), new FakeGenerator());

        GenerationView ended = await(generations.start(fake(Map.of("delayMillis", "10000"))).id());

        assertThat(ended.state()).isEqualTo("failed");
        assertThat(ended.error()).contains("did not finish within 0 s").contains("workbench.generation.timeout");
        assertThat(fixture.workbench.drafts().list(null)).isEmpty();
    }

    @Test
    void aGeneratorThatRefusesTheLimitIsAFailureAndOneThatIgnoresItHasItsResultThrownAway() {
        fixture.close();
        start(new GenerationSettings(null, 2, 0, null), new FakeGenerator(), new Greedy(null));

        GenerationView refused = await(generations.start(fake(Map.of("count", "5"))).id());
        GenerationView ignored = await(generations.start(new StartGeneration("greedy", "s1", "R4", new TargetSpec(
                "resource-type", "Patient", null), null, null)).id());

        assertThat(refused.state()).isEqualTo("failed");
        assertThat(refused.error()).contains("more than the limit of 2");
        assertThat(ignored.state()).isEqualTo("failed");
        assertThat(ignored.error()).contains("The result has 3 artifacts, more than the limit of 2")
                .contains("it was thrown away");
        assertThat(fixture.workbench.drafts().list(null)).isEmpty();
    }

    @Test
    void aFailureOfTheGeneratorIsTheGenerationsErrorAndTheNextGenerationIsPossible() {
        GenerationView failed = await(generations.start(fake(Map.of("fail", "true"))).id());

        assertThat(failed.state()).isEqualTo("failed");
        assertThat(failed.error()).isEqualTo("The fake generator was told to fail");
        assertThat(await(generations.start(fake(Map.of())).id()).state()).isEqualTo("finished");
    }

    // ---- what a generator is and is not given

    @Test
    void aGeneratorThatDoesNotWorkLocallyIsOffUntilItIsTurnedOn() {
        GeneratorView off = fixture.workbench.generators().list().stream().filter(g -> g.id().equals("remote-fake"))
                .findFirst().orElseThrow();

        assertThat(off.enabled()).isFalse();
        assertThat(off.local()).isFalse();
        assertThat(off.problem()).contains("workbench.generators.remote-fake.enabled=true");
        assertThatThrownBy(() -> generations.start(new StartGeneration("remote-fake", "s1", "R4", new TargetSpec(
                "resource-type", "Patient", null), null, null))).satisfies(e -> assertThat(kindOf(e))
                .isEqualTo(WorkbenchException.Kind.GENERATOR_FAILED)).hasMessageContaining("off until it is turned on");

        fixture.close();
        start(new GenerationSettings(null, 0, 0, Map.of("remote-fake", Map.of("enabled", "true"))), new RemoteFake());

        assertThat(await(generations.start(new StartGeneration("remote-fake", "s1", "R4", new TargetSpec("resource-type",
                "Patient", null), null, null)).id()).state()).isEqualTo("finished");
    }

    @Test
    void theSettingsOfAGeneratorAreHandedToItOnce() {
        FakeGenerator generator = new FakeGenerator();
        fixture.close();
        start(new GenerationSettings(null, 0, 0, Map.of("fake", Map.of("command", "/opt/generator"))), generator);

        assertThat(generator.settings()).containsEntry("command", "/opt/generator");
    }

    @Test
    void theListOfGeneratorsShowsTheOptionsSoAFormCanBeDrawnForOneTheFrontEndHasNeverSeen() {
        List<GeneratorView> list = fixture.workbench.generators().list();

        assertThat(list).extracting(GeneratorView::id).containsExactly("exchange", "capability", "fake", "remote-fake");
        GeneratorView exchange = list.getFirst();
        assertThat(exchange.builtIn()).isTrue();
        assertThat(exchange.accepts()).containsExactly("exchange");
        assertThat(exchange.versions()).containsExactly("R4", "R5");
        assertThat(exchange.options()).extracting(OptionView::name).containsExactly("name", "assertions", "fixtureSource",
                "dropServerAssigned");
        assertThat(exchange.options().get(2).type()).isEqualTo("choice");
        assertThat(exchange.options().get(2).allowedValues()).containsExactly("auto", "request", "response", "none");
        assertThat(list.get(1).builtIn()).isTrue();
        assertThat(list.get(2).builtIn()).isFalse();
    }

    @Test
    void aResultThatContainsTheValueOfACredentialIsThrownAwayAndTheValueIsNotSaid() {
        fixture.close();
        start(GenerationSettings.defaults(), new Greedy("Bearer s3cr3t-token-value"));
        fixture.environment.put("API_TOKEN", "s3cr3t-token-value");
        fixture.workbench.servers().create(new ServerProfile("srv", "Srv", "http://localhost:1/fhir", Map.of(
                "Authorization", "Bearer ${API_TOKEN}"), null, "R4", null, null));

        GenerationView ended = await(generations.start(new StartGeneration("greedy", "s1", "R4", new TargetSpec(
                "resource-type", "Patient", null), null, null)).id());

        assertThat(ended.state()).isEqualTo("failed");
        assertThat(ended.error()).contains("contains the value of a credential").doesNotContain("s3cr3t");
        assertThat(fixture.workbench.drafts().list(null)).isEmpty();
    }

    // ---- from an exchange, end to end

    @Test
    void anExchangeOfTheExplorerBecomesATestScriptAndAFixtureThatPassTheGatesAndAreSavedToTheSuite() {
        try (InMemoryFhirServer server = InMemoryFhirServer.start("4.0.1")) {
            server.on("POST", "/Patient", new Answer(201, "{\"resourceType\":\"Patient\",\"id\":\"42\"}",
                    Map.of("Content-Type", "application/fhir+json", "Location", server.baseUrl() + "/Patient/42/_history/1")));
            fixture.workbench.servers().create(new ServerProfile("local", "Local", server.baseUrl(), Map.of(
                    "X-Api-Key", "${KEY}"), null, "R4", null, null));
            fixture.environment.put("KEY", "very-secret-api-key");
            var exchange = fixture.workbench.explorer().send(new ExploreRequest("local", "POST", "Patient", null,
                    "{\"resourceType\":\"Patient\",\"name\":[{\"family\":\"Muster\"}]}", null));

            GenerationView started = generations.start(new StartGeneration("exchange", "s1", "R4", new TargetSpec("exchange",
                    null, List.of(exchange.id())), Map.of("assertions", "status\nresource-type"), null));
            GenerationView ended = await(started.id());

            assertThat(ended.state()).isEqualTo("finished");
            DraftView draft = fixture.workbench.drafts().get(ended.draftId(), true);
            assertThat(draft.target()).isEqualTo("REQ-0001 (POST Patient → 201)");
            assertThat(draft.artifacts()).extracting(ArtifactView::kind).containsExactly("testscript", "fixture");
            assertThat(draft.artifacts()).allSatisfy(a -> assertThat(a.savable()).isTrue());
            assertThat(draft.artifacts()).noneMatch(a -> a.content().contains("very-secret-api-key")
                    || a.content().contains(server.baseUrl()));

            SavedDraft saved = fixture.workbench.drafts().save(draft.id(), SaveDraft.asIs());

            assertThat(saved.files()).extracting(SavedDraft.SavedFile::file).containsExactly("Patient-gen-post-patient-201.json",
                    "TestScript-post-patient-201.json");
            assertThat(fixture.workbench.testScripts().check("s1", new CheckTestScript("TestScript-post-patient-201.json",
                    null)).state()).isEqualTo("ok");
            assertThat(fixture.workbench.fixtures().list("s1")).singleElement().satisfies(f -> {
                assertThat(f.usedBy()).hasSize(1);
                assertThat(f.unused()).isFalse();
            });
        }
    }

    @Test
    void theSuggestionsForAnExchangeAreOnlyTheStatusByDefaultAndEachHasItsPreview() {
        try (InMemoryFhirServer server = InMemoryFhirServer.start("4.0.1")) {
            server.on("GET", "/Patient/1", Answer.json(200, "{\"resourceType\":\"Patient\",\"id\":\"1\",\"name\":[{"
                    + "\"family\":\"Muster\",\"given\":[\"Anna\"]}],\"active\":true}"));
            fixture.workbench.servers().create(new ServerProfile("local", "Local", server.baseUrl(), Map.of(), null, "R4",
                    null, null));
            var exchange = fixture.workbench.explorer().send(new ExploreRequest("local", "GET", "Patient/1", null, null,
                    null));

            List<SuggestionView> suggestions = fixture.workbench.suggestions().forExchange(exchange.id(), null);

            assertThat(suggestions).filteredOn(SuggestionView::defaultOn).extracting(SuggestionView::id).containsExactly("status");
            assertThat(suggestions).extracting(SuggestionView::id).contains("content-type", "resource-type",
                    "value:name[0].family", "value:name[0].given[0]", "value:active", "id-variable");
            assertThat(suggestions).filteredOn(s -> s.kind().equals("assertion")).allSatisfy(s ->
                    assertThat(s.outcome()).as(s.id()).isEqualTo("pass"));
            assertThat(suggestions.stream().filter(s -> s.id().equals("status")).findFirst().orElseThrow().described())
                    .contains("200");
            assertThat(suggestions.stream().filter(s -> s.id().equals("id-variable")).findFirst().orElseThrow().kind())
                    .isEqualTo("variable");
        }
    }

    @Test
    void anExchangeThatIsNotInThisSessionHasNoSuggestions() {
        assertThatThrownBy(() -> fixture.workbench.suggestions().forExchange("REQ-0099", null))
                .satisfies(e -> assertThat(kindOf(e)).isEqualTo(WorkbenchException.Kind.NOT_FOUND));
        assertThat(Samples.PATIENT).isNotNull();
    }
}
