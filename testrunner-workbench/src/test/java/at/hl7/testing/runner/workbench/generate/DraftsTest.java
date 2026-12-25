package at.hl7.testing.runner.workbench.generate;

import at.hl7.testing.runner.core.model.ContentFormat;
import at.hl7.testing.runner.core.model.FhirVersion;
import at.hl7.testing.runner.core.spi.ValidationResult;
import at.hl7.testing.runner.workbench.Samples;
import at.hl7.testing.runner.workbench.WorkbenchFixture;
import at.hl7.testing.runner.workbench.author.CheckTestScript;
import at.hl7.testing.runner.workbench.common.WorkbenchException;
import at.hl7.testing.runner.workbench.generator.Artifact;
import at.hl7.testing.runner.workbench.generator.FakeGenerator;
import at.hl7.testing.runner.workbench.generator.GenerationContext;
import at.hl7.testing.runner.workbench.generator.GenerationRequest;
import at.hl7.testing.runner.workbench.generator.GenerationResult;
import at.hl7.testing.runner.workbench.generator.Target;
import at.hl7.testing.runner.workbench.generator.TargetKind;
import at.hl7.testing.runner.workbench.validate.StubBackends;
import at.hl7.testing.runner.workbench.workspace.Suite;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Drafts (ADR-0034, ADR-0037): kept in the workspace with their provenance, checked by the same gates as everything that enters
 * a suite, saved as a whole – fixtures before TestScripts, nothing overwritten that was not named, nothing written if one
 * artifact fails.
 */
class DraftsTest {

    static final GenerationContext CONTEXT = new GenerationContext() {
        @Override
        public void progress(String message, Double fraction) {
        }

        @Override
        public boolean isCancelled() {
            return false;
        }

        @Override
        public int maxArtifacts() {
            return 100;
        }

        @Override
        public int maxArtifactCharacters() {
            return 1_000_000;
        }
    };

    @TempDir
    Path workspace;
    @TempDir
    Path cache;
    @TempDir
    Path outside;
    StubBackends backends = new StubBackends().withManaged();
    WorkbenchFixture fixture;
    Drafts drafts;
    Path root;

    @BeforeEach
    void start() {
        backends.managed = request -> request.resource().text().contains("INVALID")
                ? new ValidationResult(List.of(new ValidationResult.Issue(ValidationResult.Severity.ERROR, "Patient",
                "INVALID content"))) : new ValidationResult(List.of());
        fixture = new WorkbenchFixture(workspace, cache, backends, List.of(), null);
        drafts = fixture.workbench.drafts();
        fixture.workbench.suites().create(new Suite("s1", "s1", "R4", List.of(), null, null));
        root = fixture.workbench.workspace().root().resolve("s1");
    }

    @AfterEach
    void stop() {
        fixture.close();
    }

    GenerationResult fake(int count, boolean invalidLast) {
        return new FakeGenerator().generate(new GenerationRequest(FhirVersion.R4, List.of(), Target.of(
                TargetKind.RESOURCE_TYPE, "Patient"), Map.of("count", String.valueOf(count), "invalidLast",
                String.valueOf(invalidLast)), 7L, Set.of()), CONTEXT);
    }

    DraftView draft(GenerationResult result) {
        return drafts.create("s1", "fake", "1.0", "Fake – Patient", FhirVersion.R4, Map.of("count", "2"), 7L,
                "resource-type Patient", result, Set.of());
    }

    static WorkbenchException.Kind kindOf(Throwable e) {
        return ((WorkbenchException) e).kind();
    }

    ArtifactView artifact(DraftView draft, String kind) {
        return draft.artifacts().stream().filter(a -> a.kind().equals(kind)).findFirst().orElseThrow();
    }

    // ---- creating and reading

    @Test
    void aResultIsKeptAsAFolderOfTheRunnersLayoutWithItsProvenance() throws IOException {
        DraftView draft = draft(fake(2, false));

        Path folder = fixture.workbench.workspace().folder().resolve("drafts").resolve(draft.id());
        assertThat(folder.resolve("draft.json")).exists();
        assertThat(draft.artifacts()).extracting(ArtifactView::kind).containsExactly("testscript", "fixture", "fixture");
        try (Stream<Path> files = Files.list(folder.resolve("Example_Instances"))) {
            assertThat(files).hasSize(2);
        }
        assertThat(folder.resolve("Test_Scripts").resolve(draft.artifacts().getFirst().name())).exists();
        assertThat(draft.generator()).isEqualTo("fake");
        assertThat(draft.generatorVersion()).isEqualTo("1.0");
        assertThat(draft.options()).containsEntry("count", "2");
        assertThat(draft.seed()).isEqualTo(7L);
        assertThat(draft.target()).isEqualTo("resource-type Patient");
        assertThat(draft.notes()).containsExactly("Everything here is made up for tests");
        assertThat(drafts.list(null)).singleElement().satisfies(summary -> {
            assertThat(summary.id()).isEqualTo(draft.id());
            assertThat(summary.testScripts()).isEqualTo(1);
            assertThat(summary.fixtures()).isEqualTo(2);
            assertThat(summary.savedAt()).isNull();
        });
        assertThat(root.resolve("Test_Scripts")).as("the suite does not see a draft").doesNotExist();
    }

    @Test
    void aTestScriptOfTheDraftFindsItsFixturesAmongTheDraftsFilesBeforeTheSuite() {
        DraftView draft = draft(fake(2, false));

        ArtifactView testScript = artifact(draft, "testscript");

        assertThat(testScript.check().state()).isEqualTo("ok");
        assertThat(testScript.check().fixtures()).hasSize(2).allSatisfy(f -> {
            assertThat(f.origin()).isEqualTo("example-instance");
            assertThat(f.location()).isEqualTo("draft");
        });
        assertThat(testScript.savable()).isTrue();
        assertThat(testScript.validation()).as("not asked for yet").isNull();
    }

    @Test
    void validationIsOnlyDoneWhenAskedForBecauseItTakesAsLongAsTheValidator() {
        DraftView draft = draft(fake(1, false));

        DraftView validated = drafts.get(draft.id(), true);

        assertThat(artifact(draft, "fixture").fixture().validations()).singleElement()
                .satisfies(v -> assertThat(v.reason()).isEqualTo("Not validated yet"));
        assertThat(artifact(validated, "testscript").validation().state()).isEqualTo("valid");
        assertThat(artifact(validated, "fixture").fixture().state()).isEqualTo("valid");
    }

    @Test
    void aNameAGeneratorProposesIsCheckedBeforeItIsShownAndNeverUsedAsAPath() {
        Artifact script = Artifact.testScript("ts", "../../evil.json", FhirVersion.R4, ContentFormat.JSON,
                Samples.containedTestScript("t"), List.of());
        Artifact fixtureA = Artifact.fixture("fx", "Patient-a.json", FhirVersion.R4, ContentFormat.JSON, Samples.PATIENT,
                List.of());
        Artifact fixtureB = Artifact.fixture("fy", "Patient-a.json", FhirVersion.R4, ContentFormat.JSON, Samples.PATIENT,
                List.of());

        DraftView draft = drafts.create("s1", "ext", "1", "External", FhirVersion.R4, Map.of(), null, "x",
                new GenerationResult(List.of(script, fixtureA, fixtureB), List.of()), Set.of("Patient-a-2.json"));

        assertThat(draft.artifacts()).extracting(ArtifactView::name).containsExactly("TestScript-generated-ts.json",
                "Patient-a.json", "Patient-a-3.json");
        assertThat(draft.artifacts().get(0).nameNote()).contains("'../../evil.json'", "no acceptable file name");
        assertThat(draft.artifacts().get(1).nameNote()).isNull();
        assertThat(draft.artifacts().get(2).nameNote()).contains("is taken");
        assertThat(workspace.resolve("evil.json")).doesNotExist();
    }

    @Test
    void aDraftIdThatIsNoIdIsNoDraft() {
        assertThatThrownBy(() -> drafts.get("../etc", false)).satisfies(e -> assertThat(kindOf(e))
                .isEqualTo(WorkbenchException.Kind.NOT_FOUND));
        assertThatThrownBy(() -> drafts.get("d-nope", false)).satisfies(e -> assertThat(kindOf(e))
                .isEqualTo(WorkbenchException.Kind.NOT_FOUND));
    }

    // ---- keeping and fixing text

    @Test
    void aTestScriptThatDidNotPassIsKeptAsADraftAndCanBeFixedThenSaved() {
        String broken = Samples.testScript("fixme", "Patient/missing", null);

        DraftView kept = drafts.create(new NewDraft("s1", null, null, List.of(new NewDraft.NewArtifact("testscript",
                "TestScript-fixme.json", broken, null, null))));

        assertThat(kept.generator()).isEqualTo("manual");
        assertThat(kept.artifacts().getFirst().savable()).isFalse();
        assertThat(kept.artifacts().getFirst().reasons()).singleElement().asString().startsWith("No Example Instance found");
        assertThatThrownBy(() -> drafts.save(kept.id(), SaveDraft.asIs())).isInstanceOfSatisfying(WorkbenchException.class,
                e -> {
                    assertThat(e.kind()).isEqualTo(WorkbenchException.Kind.CHECK_FAILED);
                    assertThat(e.problems()).singleElement().asString().startsWith("TestScript-fixme.json: No Example Instance");
                });
        assertThat(root.resolve("Test_Scripts")).as("nothing was written").doesNotExist();

        DraftView fixed = drafts.update(kept.id(), "a1", new UpdateArtifact(null, Samples.containedTestScript("fixme"),
                null, null));

        assertThat(fixed.artifacts().getFirst().savable()).isTrue();
        assertThat(drafts.save(kept.id(), SaveDraft.asIs()).files()).singleElement()
                .satisfies(f -> assertThat(f.file()).isEqualTo("TestScript-fixme.json"));
    }

    @Test
    void renamingAnArtifactMovesItsFileAndTheNameIsCheckedAsEveryNameIs() {
        DraftView draft = draft(fake(1, false));
        String id = artifact(draft, "fixture").id();

        DraftView renamed = drafts.update(draft.id(), id, new UpdateArtifact("Patient-renamed.json", null, null, null));

        assertThat(artifact(renamed, "fixture").name()).isEqualTo("Patient-renamed.json");
        assertThat(fixture.workbench.workspace().folder().resolve("drafts").resolve(draft.id()).resolve("Example_Instances"))
                .isDirectoryContaining(p -> p.getFileName().toString().equals("Patient-renamed.json"));
        assertThatThrownBy(() -> drafts.update(draft.id(), id, new UpdateArtifact("../x.json", null, null, null)))
                .satisfies(e -> assertThat(kindOf(e)).isEqualTo(WorkbenchException.Kind.VALIDATION));
        assertThatThrownBy(() -> drafts.update(draft.id(), id, new UpdateArtifact("Patient-x.xml", null, null, null)))
                .hasMessageContaining("does not end in .json");
        assertThatThrownBy(() -> drafts.update(draft.id(), artifact(renamed, "testscript").id(), new UpdateArtifact(
                "TestScript-x.json", null, "wrong", null))).hasMessageContaining("'valid' or 'invalid'");
    }

    @Test
    void textThatIsNotAcceptableIsRefusedWhenKept() {
        assertThatThrownBy(() -> drafts.create(new NewDraft("s1", null, null, List.of(new NewDraft.NewArtifact("fixture",
                "x.json", "{}", null, null))))).satisfies(e -> assertThat(kindOf(e))
                .isEqualTo(WorkbenchException.Kind.VALIDATION));
        assertThatThrownBy(() -> drafts.create(new NewDraft("s1", null, null, List.of()))).hasMessageContaining("at least one");
        assertThatThrownBy(() -> drafts.create(new NewDraft("s1", null, null, List.of(new NewDraft.NewArtifact("what",
                null, "{}", null, null))))).hasMessageContaining("'testscript' or 'fixture'");
    }

    // ---- saving

    @Test
    void theWholeResultIsWrittenFixturesFirstAndTheDraftIsKeptAsSaved() throws IOException {
        DraftView draft = draft(fake(2, false));

        SavedDraft saved = drafts.save(draft.id(), SaveDraft.asIs());

        assertThat(saved.files()).extracting(SavedDraft.SavedFile::kind).containsExactly("fixture", "fixture", "testscript");
        assertThat(saved.files()).allSatisfy(f -> assertThat(f.replaced()).isFalse());
        assertThat(root.resolve("Test_Scripts").resolve(artifact(draft, "testscript").name())).exists();
        assertThat(root.resolve("Example_Instances")).isDirectoryContaining(p -> p.getFileName().toString()
                .startsWith("Patient-fake-"));
        assertThat(saved.draft().savedAt()).isNotNull();
        assertThat(saved.draft().savedFiles()).hasSize(3);
        assertThat(drafts.list(null).getFirst().savedAt()).isNotNull();
        assertThat(fixture.workbench.testScripts().check("s1", new CheckTestScript(
                artifact(draft, "testscript").name(), null)).state()).as("the saved TestScript passes the check in the suite")
                .isEqualTo("ok");
    }

    @Test
    void nothingIsWrittenIfOneArtifactIsInvalidThoughMeantToBeValid() {
        DraftView draft = draft(fake(2, false));
        drafts.update(draft.id(), artifact(draft, "fixture").id(), new UpdateArtifact(null,
                "{\"resourceType\":\"Patient\",\"id\":\"x\",\"name\":[{\"family\":\"INVALID\"}]}", null, null));

        assertThatThrownBy(() -> drafts.save(draft.id(), SaveDraft.asIs())).isInstanceOfSatisfying(WorkbenchException.class,
                e -> {
                    assertThat(e.kind()).isEqualTo(WorkbenchException.Kind.CHECK_FAILED);
                    assertThat(e.getMessage()).startsWith("Nothing is written: 1 problem in the result");
                    assertThat(e.problems()).singleElement().asString().contains("Invalid against the base specification");
                });
        assertThat(root.resolve("Example_Instances")).doesNotExist();
        assertThat(root.resolve("Test_Scripts")).doesNotExist();
    }

    @Test
    void aFixtureMeantToBeInvalidIsSavedAndMarkedWithTheReasonTheGeneratorGave() throws IOException {
        DraftView draft = draft(fake(2, true));
        ArtifactView negative = draft.artifacts().stream().filter(a -> a.expectation().equals("invalid")).findFirst()
                .orElseThrow();
        drafts.update(draft.id(), negative.id(), new UpdateArtifact(null,
                "{\"resourceType\":\"Patient\",\"id\":\"neg\",\"name\":[{\"family\":\"INVALID\"}]}", null, null));

        SavedDraft saved = drafts.save(draft.id(), SaveDraft.asIs());

        assertThat(saved.files()).hasSize(3);
        assertThat(Files.readString(fixture.workbench.workspace().file())).contains("expectation: invalid")
                .contains("A negative example");
        assertThat(fixture.workbench.fixtures().list("s1")).filteredOn(f -> f.expectation().equals("invalid"))
                .singleElement().satisfies(f -> assertThat(f.reason()).contains("A negative example"));
    }

    @Test
    void aFileThatExistsIsOverwrittenOnlyWhenTheRequestNamesIt() throws IOException {
        DraftView draft = draft(fake(1, false));
        String fixtureName = artifact(draft, "fixture").name();
        Samples.write(root.resolve("Example_Instances"), fixtureName, "{\"resourceType\":\"Patient\",\"id\":\"mine\"}");

        assertThatThrownBy(() -> drafts.save(draft.id(), SaveDraft.asIs())).isInstanceOfSatisfying(WorkbenchException.class,
                e -> {
                    assertThat(e.kind()).isEqualTo(WorkbenchException.Kind.CONFLICT);
                    assertThat(e.problems()).containsExactly(fixtureName);
                });
        assertThat(Files.readString(root.resolve("Example_Instances").resolve(fixtureName))).contains("mine");
        assertThat(root.resolve("Test_Scripts")).as("not even the TestScript").doesNotExist();

        SavedDraft saved = drafts.save(draft.id(), new SaveDraft(null, List.of(fixtureName)));

        assertThat(saved.files()).filteredOn(SavedDraft.SavedFile::replaced).extracting(SavedDraft.SavedFile::file)
                .containsExactly(fixtureName);
        assertThat(Files.readString(root.resolve("Example_Instances").resolve(fixtureName))).doesNotContain("mine");
    }

    @Test
    void theAuthorCanSaveUnderOtherNamesAsLongAsTheFixturesAreStillFoundByTheTestScript() {
        DraftView draft = draft(fake(1, false));
        String fixtureId = artifact(draft, "fixture").id();

        assertThatThrownBy(() -> drafts.save(draft.id(), new SaveDraft(Map.of(fixtureId, "Patient-elsewhere.json"), null)))
                .isInstanceOfSatisfying(WorkbenchException.class, e -> {
                    assertThat(e.kind()).isEqualTo(WorkbenchException.Kind.CHECK_FAILED);
                    assertThat(e.problems()).singleElement().asString().contains("No Example Instance found");
                });
        assertThatThrownBy(() -> drafts.save(draft.id(), new SaveDraft(Map.of(fixtureId, "../x.json"), null)))
                .satisfies(e -> assertThat(kindOf(e)).isEqualTo(WorkbenchException.Kind.VALIDATION));
        assertThat(root.resolve("Example_Instances")).doesNotExist();
    }

    @Test
    void theListCanBeNarrowedToTheDraftsOfOneSuiteAndShowsAllOtherwise() {
        fixture.workbench.suites().create(new Suite("s2", "s2", "R4", List.of(), null, null));
        DraftView first = draft(fake(1, false));
        DraftView other = drafts.create("s2", "fake", "1.0", "Fake – other", FhirVersion.R4, Map.of(), null, "x",
                fake(1, false), Set.of());

        assertThat(drafts.list(null)).extracting(DraftSummary::id).containsExactlyInAnyOrder(first.id(), other.id());
        assertThat(drafts.list("s1")).extracting(DraftSummary::id).containsExactly(first.id());
        assertThat(drafts.list("s2")).extracting(DraftSummary::id).containsExactly(other.id());
        assertThat(drafts.list("nobody")).isEmpty();
    }

    /** Its suite is not known, so it is in the list of every suite: nobody would find it otherwise. */
    @Test
    void aDraftThatCannotBeReadIsListedWithTheReasonNextToTheOthers() throws IOException {
        DraftView good = draft(fake(1, false));
        String cut = draft(fake(1, false)).id();
        String empty = draft(fake(1, false)).id();
        Files.writeString(folder(cut).resolve("draft.json"), "{\"id\": \"d-1\", \"sui");
        Files.writeString(folder(empty).resolve("draft.json"), "{}");

        List<DraftSummary> listed = drafts.list("s1");

        assertThat(listed).extracting(DraftSummary::id).containsExactlyInAnyOrder(good.id(), cut, empty);
        assertThat(listed).filteredOn(d -> d.id().equals(good.id())).singleElement()
                .satisfies(d -> assertThat(d.problem()).isNull());
        assertThat(listed).filteredOn(d -> d.id().equals(cut)).singleElement()
                .satisfies(d -> assertThat(d.problem()).contains(cut, "cannot be read"));
        assertThat(listed).filteredOn(d -> d.id().equals(empty)).singleElement()
                .satisfies(d -> assertThat(d.problem()).contains("cannot be read", "suite"));
        assertThatThrownBy(() -> drafts.get(cut, false)).satisfies(e -> assertThat(kindOf(e))
                .isEqualTo(WorkbenchException.Kind.WORKSPACE_INVALID));
    }

    @Test
    void aDraftThatCannotBeReadCanBeThrownAway() throws IOException {
        String id = draft(fake(1, false)).id();
        Files.writeString(folder(id).resolve("draft.json"), "no JSON");

        drafts.delete(id);

        assertThat(folder(id)).doesNotExist();
        assertThat(drafts.list(null)).isEmpty();
    }

    /** The files of a draft are replaced as a whole, and the old one goes last: a failure in between loses no text. */
    @Test
    void anUpdateThatCannotBeWrittenKeepsTheOldText() throws IOException {
        DraftView draft = draft(fake(1, false));
        ArtifactView old = artifact(draft, "fixture");
        Path folder = folder(draft.id()).resolve("Example_Instances");
        Files.createDirectories(folder.resolve("Patient-new.json").resolve("in-the-way"));

        assertThatThrownBy(() -> drafts.update(draft.id(), old.id(), new UpdateArtifact("Patient-new.json",
                old.content().replace("}", " }"), null, null))).satisfies(e -> assertThat(kindOf(e))
                .isEqualTo(WorkbenchException.Kind.WORKSPACE_INVALID));

        assertThat(artifact(drafts.get(draft.id(), false), "fixture").content()).isEqualTo(old.content());
        try (Stream<Path> files = Files.list(folder)) {
            assertThat(files.map(f -> f.getFileName().toString())).as("no temporary file stays")
                    .containsExactlyInAnyOrder(old.name(), "Patient-new.json");
        }
    }

    private Path folder(String draftId) {
        return fixture.workbench.workspace().folder().resolve("drafts").resolve(draftId);
    }

    @Test
    void aSuiteOutsideTheWorkspaceIsNeverWrittenTo() {
        fixture.workbench.suites().create(new Suite("external", outside.toString(), "R4", List.of(), null, null));
        DraftView draft = drafts.create("external", "fake", "1.0", "x", FhirVersion.R4, Map.of(), null, "x", fake(1, false),
                Set.of());

        assertThatThrownBy(() -> drafts.save(draft.id(), SaveDraft.asIs())).satisfies(e -> assertThat(kindOf(e))
                .isEqualTo(WorkbenchException.Kind.PATH_OUTSIDE_WORKSPACE));
        assertThat(outside.resolve("Test_Scripts")).doesNotExist();
        assertThat(outside.resolve("Example_Instances")).doesNotExist();
    }

    @Test
    void aDraftIsThrownAwayWithoutTouchingWhatWasSaved() {
        DraftView draft = draft(fake(1, false));
        drafts.save(draft.id(), SaveDraft.asIs());

        drafts.delete(draft.id());

        assertThat(drafts.list(null)).isEmpty();
        assertThat(root.resolve("Test_Scripts")).isNotEmptyDirectory();
    }
}
