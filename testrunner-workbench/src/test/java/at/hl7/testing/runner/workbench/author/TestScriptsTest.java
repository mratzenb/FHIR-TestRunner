package at.hl7.testing.runner.workbench.author;

import at.hl7.testing.runner.workbench.Samples;
import at.hl7.testing.runner.workbench.WorkbenchFixture;
import at.hl7.testing.runner.workbench.common.WorkbenchException;
import at.hl7.testing.runner.workbench.validate.StubBackends;
import at.hl7.testing.runner.workbench.validate.ValidationView;
import at.hl7.testing.runner.workbench.workspace.IgEntry;
import at.hl7.testing.runner.workbench.workspace.IgSource;
import at.hl7.testing.runner.workbench.workspace.Suite;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The TestScripts of a suite (ADR-0034): read, check, validate, add, edit, delete – with the runner's own checks, the rules of
 * ADR-0031 for files, and the same gates for everything that enters a suite.
 */
class TestScriptsTest {

    @TempDir
    Path workspace;
    @TempDir
    Path cache;
    @TempDir
    Path outside;
    StubBackends backends = new StubBackends();
    WorkbenchFixture fixture;
    TestScripts testScripts;
    Path scripts;
    Path examples;

    @BeforeEach
    void start() {
        fixture = new WorkbenchFixture(workspace, cache, backends, List.of(), null);
        testScripts = fixture.workbench.testScripts();
        fixture.workbench.suites().create(new Suite("s1", "s1", "R4", List.of(), null, null));
        fixture.workbench.suites().create(new Suite("auto", "auto", "AUTO", List.of(), null, null));
        Path root = fixture.workbench.workspace().root().resolve("s1");
        scripts = root.resolve("Test_Scripts");
        examples = root.resolve("Example_Instances");
        Samples.write(examples, "Patient-pat-1.json", Samples.PATIENT);
        Samples.write(examples, "Organization-org-1.json", Samples.ORGANIZATION);
    }

    @AfterEach
    void stop() {
        fixture.close();
    }

    static SaveTestScript save(String text) {
        return new SaveTestScript(null, text, false);
    }

    static WorkbenchException.Kind kindOf(Throwable e) {
        return ((WorkbenchException) e).kind();
    }

    // ---- reading

    @Test
    void theListSaysForEachFileWhetherItReadsAndWhatARunWouldReport() {
        Samples.write(scripts, "TestScript-good.json", Samples.testScript("good", "Patient/pat-1", null));
        Samples.write(scripts, "TestScript-bad.json", Samples.testScript("bad", "Patient/nobody", null));
        Samples.write(scripts, "TestScript-garbage.json", "{ this is not a TestScript");
        Samples.write(scripts, "notes.txt", "ignored: no .json or .xml");

        List<TestScriptEntry> entries = testScripts.list("s1");

        assertThat(entries).extracting(TestScriptEntry::file).containsExactly("TestScript-bad.json",
                "TestScript-garbage.json", "TestScript-good.json");
        assertThat(entries).extracting(TestScriptEntry::state).containsExactly("problems", "unreadable", "ok");
        TestScriptEntry good = entries.get(2);
        assertThat(good.version()).isEqualTo("R4");
        assertThat(good.name()).isEqualTo("good");
        assertThat(good.tests()).isEqualTo(1);
        assertThat(entries.getFirst().message()).startsWith("No Example Instance found for fixture 'patient'");
    }

    @Test
    void theListNamesTheDestinationsATestScriptAddressesSoThatASuiteKnowsWhichServersItNeedsToMap() {
        Samples.write(scripts, "TestScript-one.json", Samples.containedTestScript("one"));
        Samples.write(scripts, "TestScript-two.json", Samples.twoServersTestScript("two"));

        List<TestScriptEntry> entries = testScripts.list("s1");

        assertThat(entries).extracting(TestScriptEntry::file, TestScriptEntry::destinations).containsExactly(
                org.assertj.core.groups.Tuple.tuple("TestScript-one.json", List.of()),
                org.assertj.core.groups.Tuple.tuple("TestScript-two.json", List.of(1, 2)));
        assertThat(testScripts.check("s1", new CheckTestScript(null, Samples.twoServersTestScript("two"))).destinations())
                .as("a check of a text says it too, as it is typed").containsExactly(1, 2);
    }

    @Test
    void aFileIsReadAsItIsWithoutTouchingItsText() throws IOException {
        String text = Samples.testScript("good", "Patient/pat-1", null).replace("\"status\":\"draft\",",
                "\"status\":\"draft\",\n   \"publisher\":\"kept although the runner ignores it\",");
        Samples.write(scripts, "TestScript-good.json", text);

        TestScriptFile file = testScripts.read("s1", "TestScript-good.json");

        assertThat(file.text()).isEqualTo(text);
        assertThat(file.format()).isEqualTo("json");
        assertThat(file.writable()).isTrue();
    }

    @Test
    void aNameThatIsNoFileNameOrNoFileIsRefused() {
        assertThatThrownBy(() -> testScripts.read("s1", "../s1/TestScript-x.json")).isInstanceOf(WorkbenchException.class)
                .satisfies(e -> assertThat(kindOf(e)).isEqualTo(WorkbenchException.Kind.VALIDATION));
        assertThatThrownBy(() -> testScripts.read("s1", "TestScript-missing.json"))
                .satisfies(e -> assertThat(kindOf(e)).isEqualTo(WorkbenchException.Kind.NOT_FOUND));
        assertThatThrownBy(() -> testScripts.read("nope", "TestScript-x.json"))
                .satisfies(e -> assertThat(kindOf(e)).isEqualTo(WorkbenchException.Kind.NOT_FOUND));
    }

    // ---- check

    @Test
    void aCheckShowsWhichFileEveryFixtureResolvesToAndWhoUsesIt() {
        CheckedTestScript checked = testScripts.check("s1", new CheckTestScript(null,
                Samples.testScript("good", "Patient/pat-1", null)));

        assertThat(checked.state()).isEqualTo("ok");
        assertThat(checked.version()).isEqualTo("R4");
        assertThat(checked.format()).isEqualTo("json");
        assertThat(checked.tests()).isEqualTo(1);
        assertThat(checked.suggestedName()).isEqualTo("TestScript-good.json");
        assertThat(checked.fixtures()).singleElement().satisfies(fixture -> {
            assertThat(fixture.id()).isEqualTo("patient");
            assertThat(fixture.origin()).isEqualTo("example-instance");
            assertThat(fixture.file()).isEqualTo("Patient-pat-1.json");
            assertThat(fixture.location()).isEqualTo("suite");
            assertThat(fixture.resourceType()).isEqualTo("Patient");
            assertThat(fixture.usedBy()).containsExactly("Test 'create', action 1: sourceId");
        });
    }

    @Test
    void aMissingFixtureIsTheLoadErrorARunWouldGiveBeforeAnythingIsSentWithEveryFileTried() {
        CheckedTestScript checked = testScripts.check("s1", new CheckTestScript(null,
                Samples.testScript("bad", "Patient/nobody", null)));

        assertThat(checked.state()).isEqualTo("problems");
        assertThat(checked.problems()).singleElement().asString().startsWith("No Example Instance found for fixture"
                + " 'patient' referencing 'Patient/nobody'");
        assertThat(checked.fixtures().getFirst().origin()).isEqualTo("missing");
        assertThat(checked.fixtures().getFirst().tried()).contains("Patient-nobody.json", "Patient-nobody.xml",
                "nobody.json");
    }

    @Test
    void aContainedFixtureIsFoundInTheTestScriptItself() {
        CheckedTestScript checked = testScripts.check("s1", new CheckTestScript(null, Samples.containedTestScript("c")));

        assertThat(checked.state()).isEqualTo("ok");
        assertThat(checked.fixtures().getFirst().origin()).isEqualTo("contained");
        assertThat(checked.fixtures().getFirst().file()).isNull();
    }

    @Test
    void theChecksOfARunAreAppliedAndNameThePlace() {
        String text = Samples.testScript("good", "Patient/pat-1", null).replace("\"sourceId\":\"patient\"",
                "\"sourceId\":\"nobody\"");

        CheckedTestScript checked = testScripts.check("s1", new CheckTestScript(null, text));

        assertThat(checked.problems()).anyMatch(p -> p.startsWith("Test 'create', action 1: sourceId 'nobody' is neither"));
    }

    @Test
    void aTextThatIsNoTestScriptIsUnreadableAndSaysWhy() {
        CheckedTestScript checked = testScripts.check("auto", new CheckTestScript(null, "{\"resourceType\":\"Patient\"}"));

        assertThat(checked.state()).isEqualTo("unreadable");
        assertThat(checked.version()).isNull();
        assertThat(checked.problems()).singleElement().asString().contains("could not be determined");
    }

    @Test
    void whatThisRunnerDoesBeyondTheSpecificationIsNotedOnTheFixtureAndNeverBlocks() {
        Samples.write(examples, "Patient-ph.json", "{\"resourceType\":\"Patient\",\"id\":\"${pid}\","
                + "\"managingOrganization\":{\"reference\":\"Organization/org-1\"}}");
        String text = Samples.testScript("beyond", "Patient/ph", null).replace("\"fixture\":[",
                "\"variable\":[{\"name\":\"pid\",\"defaultValue\":\"p1\"}],\n \"fixture\":[{\"id\":\"organization\","
                        + "\"autocreate\":false,\"autodelete\":false,\"resource\":{\"reference\":\"Organization/org-1\"}},");
        text = text.replace("\"sourceId\":\"patient\",", "\"sourceId\":\"patient\",\"label\":\"x\",");

        CheckedTestScript checked = testScripts.check("s1", new CheckTestScript(null, text));

        FixtureLink patient = checked.fixtures().stream().filter(f -> f.id().equals("patient")).findFirst().orElseThrow();
        assertThat(patient.notes()).hasSize(2);
        assertThat(patient.notes().get(0)).contains("${pid}", "another test engine will not");
        assertThat(patient.notes().get(1)).contains("Organization/org-1", "fixture 'organization'",
                "rewrite-references=none");
    }

    @Test
    void aFileOfTheSuiteCanBeCheckedByItsName() {
        Samples.write(scripts, "TestScript-good.json", Samples.testScript("good", "Patient/pat-1", null));

        CheckedTestScript checked = testScripts.check("s1", new CheckTestScript("TestScript-good.json", null));

        assertThat(checked.state()).isEqualTo("ok");
        assertThat(checked.file()).isEqualTo("TestScript-good.json");
        assertThat(checked.exists()).isTrue();
        assertThatThrownBy(() -> testScripts.check("s1", new CheckTestScript(null, null)))
                .satisfies(e -> assertThat(kindOf(e)).isEqualTo(WorkbenchException.Kind.VALIDATION));
    }

    // ---- profile coverage

    @Test
    void aProfileTheSuitesIgDefinesIsCoveredAndOneItDoesNotIsSaidAsSuchWithWhereASimilarOneIs() {
        fixture.workbench.igs().create(new IgEntry("example", "Example", IgSource.ofPackage("example.ig#1.0.0"), null, null));
        fixture.workbench.igs().create(new IgEntry("other", "Other", IgSource.ofPackage("other.ig#1.0.0"), null, null));
        fixture.workbench.suites().create(new Suite("s2", "s2", "R4", List.of("example"), null, null));
        Samples.write(fixture.workbench.workspace().root().resolve("s2/Example_Instances"), "Patient-pat-1.json",
                Samples.PATIENT);

        CheckedTestScript covered = testScripts.check("s2", new CheckTestScript(null, Samples.testScript("a",
                "Patient/pat-1", WorkbenchFixture.EXAMPLE_PATIENT)));
        CheckedTestScript republished = testScripts.check("s2", new CheckTestScript(null, Samples.testScript("b",
                "Patient/pat-1", "http://republished.example.org/fhir/StructureDefinition/example-patient")));
        CheckedTestScript elsewhere = testScripts.check("s2", new CheckTestScript(null, Samples.testScript("c",
                "Patient/pat-1", "http://x.example.org/StructureDefinition/other-observation")));

        assertThat(covered.profiles()).singleElement().satisfies(p -> {
            assertThat(p.status()).isEqualTo("defined");
            assertThat(p.definedBy()).containsExactly("example");
        });
        assertThat(republished.profiles()).singleElement().satisfies(p -> {
            assertThat(p.status()).isEqualTo("undefined");
            assertThat(p.alsoDefined()).singleElement().satisfies(s -> {
                assertThat(s.url()).isEqualTo(WorkbenchFixture.EXAMPLE_PATIENT);
                assertThat(s.inSuite()).isTrue();
            });
            assertThat(p.message()).contains("a run would make validateProfileId an error")
                    .contains("it is not changed for you");
        });
        assertThat(republished.state()).as("an undefined profile does not keep the file out").isEqualTo("ok");
        assertThat(elsewhere.profiles().getFirst().alsoDefined()).singleElement().satisfies(s -> {
            assertThat(s.ig()).isEqualTo("other");
            assertThat(s.inSuite()).isFalse();
        });
    }

    @Test
    void aSuiteWithoutIgsCannotSayWhetherAProfileIsDefined() {
        CheckedTestScript checked = testScripts.check("s1", new CheckTestScript(null, Samples.testScript("a",
                "Patient/pat-1", "http://example.org/StructureDefinition/x")));

        assertThat(checked.profiles().getFirst().status()).isEqualTo("no-igs");
    }

    // ---- adding and editing

    @Test
    void aTestScriptIsAddedUnderASuggestedNameAfterItPassedTheGatesAndIsWrittenAsItIs() throws IOException {
        String text = Samples.testScript("new-one", "Patient/pat-1", null);

        SavedTestScript saved = testScripts.add("s1", save(text));

        assertThat(saved.file()).isEqualTo("TestScript-new-one.json");
        assertThat(saved.check().state()).isEqualTo("ok");
        assertThat(Files.readString(scripts.resolve("TestScript-new-one.json"))).isEqualTo(text);
        assertThat(testScripts.list("s1")).extracting(TestScriptEntry::file).containsExactly("TestScript-new-one.json");
    }

    @Test
    void aFileThatExistsIsNeverOverwrittenWithoutARequestThatSaysSo() {
        testScripts.add("s1", save(Samples.testScript("one", "Patient/pat-1", null)));

        assertThatThrownBy(() -> testScripts.add("s1", save(Samples.testScript("one", "Patient/pat-1", null))))
                .satisfies(e -> assertThat(kindOf(e)).isEqualTo(WorkbenchException.Kind.CONFLICT))
                .hasMessageContaining("replaced only by a request that names it");
        assertThat(testScripts.add("s1", new SaveTestScript("TestScript-one.json",
                Samples.testScript("one", "Organization/org-1", null), true)).file()).isEqualTo("TestScript-one.json");
    }

    @Test
    void aNameIsNeverAPath() {
        for (String name : new String[]{"../TestScript-x.json", "sub/TestScript-x.json", "x.json", "TestScript-x.txt",
                "TestScript-x\u0000.json"}) {
            assertThatThrownBy(() -> testScripts.add("s1", new SaveTestScript(name,
                    Samples.testScript("x", "Patient/pat-1", null), false))).as(name)
                    .satisfies(e -> assertThat(kindOf(e)).isEqualTo(WorkbenchException.Kind.VALIDATION));
        }
        assertThat(scripts.resolve("TestScript-x.json")).doesNotExist();
        assertThatThrownBy(() -> testScripts.add("s1", new SaveTestScript("TestScript-x.xml",
                Samples.testScript("x", "Patient/pat-1", null), false))).hasMessageContaining("the text is json");
    }

    @Test
    void aTestScriptThatFailsTheCheckIsNotWrittenAndEveryProblemIsListed() {
        String text = Samples.testScript("bad", "Patient/nobody", null).replace("\"sourceId\":\"patient\"",
                "\"sourceId\":\"nobody\"");

        assertThatThrownBy(() -> testScripts.add("s1", save(text))).isInstanceOfSatisfying(WorkbenchException.class, e -> {
            assertThat(e.kind()).isEqualTo(WorkbenchException.Kind.CHECK_FAILED);
            assertThat(e.problems()).hasSizeGreaterThanOrEqualTo(2).allSatisfy(p -> assertThat(p).startsWith("Check: "));
            assertThat(e.getMessage()).contains("It can be kept as a draft");
        });
        assertThat(scripts).as("nothing was written").doesNotExist();
    }

    @Test
    void aTextThatDoesNotReadIsRefusedAsReadNotAsCheck() {
        assertThatThrownBy(() -> testScripts.add("s1", new SaveTestScript("TestScript-x.json", "{\"resourceType\":\"X\"}",
                false))).isInstanceOfSatisfying(WorkbenchException.class, e -> assertThat(e.problems())
                .singleElement().asString().startsWith("Read: "));
    }

    @Test
    void anEditReplacesTheFileItNamesWithTheTextAsItIsAndKeepsItsFormat() throws IOException {
        Samples.write(scripts, "TestScript-good.json", Samples.testScript("good", "Patient/pat-1", null));
        String edited = Samples.testScript("good", "Patient/pat-1", null).replace("\"status\":\"draft\"",
                "\"status\":\"active\"\n,\"x-unknown\":true");

        SavedTestScript saved = testScripts.replace("s1", "TestScript-good.json", save(edited));

        assertThat(saved.file()).isEqualTo("TestScript-good.json");
        assertThat(Files.readString(scripts.resolve("TestScript-good.json"))).isEqualTo(edited);
        assertThat(saved.check().readWarnings()).anyMatch(w -> w.contains("x-unknown"));
        assertThatThrownBy(() -> testScripts.replace("s1", "TestScript-good.json", save("<TestScript/>")))
                .hasMessageContaining("does not change its format");
        assertThatThrownBy(() -> testScripts.replace("s1", "TestScript-nope.json", save(edited)))
                .satisfies(e -> assertThat(kindOf(e)).isEqualTo(WorkbenchException.Kind.NOT_FOUND));
    }

    @Test
    void aFileIsDeletedByName() {
        Samples.write(scripts, "TestScript-good.json", Samples.testScript("good", "Patient/pat-1", null));

        testScripts.delete("s1", "TestScript-good.json");

        assertThat(scripts.resolve("TestScript-good.json")).doesNotExist();
        assertThatThrownBy(() -> testScripts.delete("s1", "TestScript-good.json"))
                .satisfies(e -> assertThat(kindOf(e)).isEqualTo(WorkbenchException.Kind.NOT_FOUND));
    }

    @Test
    void aSuiteOutsideTheWorkspaceIsReadButNeverWritten() throws IOException {
        Samples.write(outside.resolve("Test_Scripts"), "TestScript-ext.json", Samples.containedTestScript("ext"));
        fixture.workbench.suites().create(new Suite("external", outside.toString(), "AUTO", List.of(), null, null));

        assertThat(testScripts.list("external")).extracting(TestScriptEntry::file).containsExactly("TestScript-ext.json");
        assertThat(testScripts.read("external", "TestScript-ext.json").writable()).isFalse();
        assertThatThrownBy(() -> testScripts.add("external", save(Samples.containedTestScript("new"))))
                .satisfies(e -> assertThat(kindOf(e)).isEqualTo(WorkbenchException.Kind.PATH_OUTSIDE_WORKSPACE))
                .hasMessageContaining("outside the workspace");
        assertThatThrownBy(() -> testScripts.delete("external", "TestScript-ext.json"))
                .satisfies(e -> assertThat(kindOf(e)).isEqualTo(WorkbenchException.Kind.PATH_OUTSIDE_WORKSPACE));
        assertThat(outside.resolve("Test_Scripts/TestScript-ext.json")).exists();
    }

    @Test
    void aLinkIsNotFollowedWhenWritingOrListing() throws IOException {
        Path target = outside.resolve("elsewhere.json");
        Files.writeString(target, Samples.containedTestScript("linked"));
        Files.createDirectories(scripts);
        Files.createSymbolicLink(scripts.resolve("TestScript-link.json"), target);

        assertThat(testScripts.list("s1")).as("a link is not a file of the suite").isEmpty();
        assertThatThrownBy(() -> testScripts.add("s1", new SaveTestScript("TestScript-link.json",
                Samples.containedTestScript("linked"), true))).satisfies(e -> assertThat(kindOf(e))
                .isEqualTo(WorkbenchException.Kind.PATH_OUTSIDE_WORKSPACE));
        assertThat(Files.readString(target)).as("what the link leads to is untouched").contains("linked");
    }

    // ---- validation

    @Test
    void validationIsNotValidatedWithoutAValidatorAndTheTestScriptIsStillSavedAsSuch() {
        ValidationView view = testScripts.validate("s1", new ValidateTestScript(null, Samples.containedTestScript("c"), null));
        SavedTestScript saved = testScripts.add("s1", save(Samples.containedTestScript("c")));

        assertThat(view.state()).isEqualTo("not-validated");
        assertThat(saved.validation().state()).as("saved, and shown as not validated").isEqualTo("not-validated");
        assertThat(saved.validation().isValid()).isFalse();
    }

    @Test
    void aTestScriptTheValidatorCallsInvalidIsNotWritten() {
        backends.withManaged();
        String noStatus = Samples.containedTestScript("c").replace("\"status\":\"draft\",", "");

        assertThat(testScripts.validate("s1", new ValidateTestScript(null, noStatus, null)).state()).isEqualTo("invalid");
        assertThatThrownBy(() -> testScripts.add("s1", save(noStatus))).isInstanceOfSatisfying(WorkbenchException.class, e -> {
            assertThat(e.kind()).isEqualTo(WorkbenchException.Kind.CHECK_FAILED);
            assertThat(e.problems()).singleElement().asString().startsWith("Validate: minimum required = 1")
                    .contains("TestScript.status");
        });
        assertThat(scripts).as("nothing was written").doesNotExist();
    }

    @Test
    void aValidTestScriptIsWrittenWithTheValidatorsAnswer() {
        backends.withManaged();

        SavedTestScript saved = testScripts.add("s1", save(Samples.containedTestScript("c")));

        assertThat(saved.validation().state()).isEqualTo("valid");
        assertThat(saved.validation().validator()).isEqualTo("managed");
    }

    @Test
    void aTextThatDoesNotReadHasNothingToValidate() {
        ValidationView view = testScripts.validate("auto", new ValidateTestScript(null, "{\"resourceType\":\"Patient\"}", null));

        assertThat(view.state()).isEqualTo("not-validated");
        assertThat(view.reason()).contains("no TestScript the runner can read");
    }

    // ---- import: a file of the workspace is read, never written

    @Test
    void aFileOfTheWorkspaceIsReadForImportAndNothingIsWritten() throws IOException {
        Path draft = fixture.workbench.workspace().root().resolve("inbox");
        Samples.write(draft, "mine.json", Samples.containedTestScript("mine"));

        ImportedFile file = testScripts.importFile("inbox/mine.json");

        assertThat(file.name()).isEqualTo("mine.json");
        assertThat(file.format()).isEqualTo("json");
        assertThat(file.text()).contains("\"id\":\"mine\"");
        assertThat(file.path()).isEqualTo("inbox/mine.json");
        assertThat(scripts).as("nothing was written to the suite").doesNotExist();
    }

    @Test
    void onlyJsonAndXmlFilesCanBeImported() throws IOException {
        Path inbox = fixture.workbench.workspace().root().resolve("inbox");
        Samples.write(inbox, "notes.txt", "hello");

        assertThatThrownBy(() -> testScripts.importFile("inbox/notes.txt")).isInstanceOf(WorkbenchException.class)
                .satisfies(e -> assertThat(kindOf(e)).isEqualTo(WorkbenchException.Kind.VALIDATION))
                .hasMessageContaining("Only a .json or .xml file");
    }

    @Test
    void aFileThatIsNotThereIsNotFound() {
        assertThatThrownBy(() -> testScripts.importFile("inbox/missing.json")).isInstanceOf(WorkbenchException.class)
                .satisfies(e -> assertThat(kindOf(e)).isEqualTo(WorkbenchException.Kind.NOT_FOUND));
    }

    @Test
    void aPathOutOfTheWorkspaceIsRefusedWhetherItIsRelativeOrAbsolute() throws IOException {
        Path secret = outside.resolve("secret.json");
        Files.writeString(secret, "{\"resourceType\":\"Patient\"}");

        assertThatThrownBy(() -> testScripts.importFile("../" + outside.getFileName() + "/secret.json"))
                .isInstanceOf(WorkbenchException.class)
                .satisfies(e -> assertThat(kindOf(e)).isEqualTo(WorkbenchException.Kind.PATH_OUTSIDE_WORKSPACE));
        assertThatThrownBy(() -> testScripts.importFile(secret.toString())).isInstanceOf(WorkbenchException.class)
                .satisfies(e -> assertThat(kindOf(e)).isEqualTo(WorkbenchException.Kind.PATH_OUTSIDE_WORKSPACE));
    }

    @Test
    void aLinkThatLeadsOutOfTheWorkspaceIsNotFollowed() throws IOException {
        Path secret = outside.resolve("secret.json");
        Files.writeString(secret, "{\"resourceType\":\"Patient\"}");
        Path inbox = Files.createDirectories(fixture.workbench.workspace().root().resolve("inbox"));
        Files.createSymbolicLink(inbox.resolve("link.json"), secret);

        assertThatThrownBy(() -> testScripts.importFile("inbox/link.json")).isInstanceOf(WorkbenchException.class)
                .satisfies(e -> assertThat(kindOf(e)).isIn(WorkbenchException.Kind.PATH_OUTSIDE_WORKSPACE,
                        WorkbenchException.Kind.NOT_FOUND));
    }
}
