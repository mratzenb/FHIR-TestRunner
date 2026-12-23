package at.hl7.testing.runner.workbench.author;

import at.hl7.testing.runner.core.spi.ValidationResult;
import at.hl7.testing.runner.workbench.Samples;
import at.hl7.testing.runner.workbench.WorkbenchFixture;
import at.hl7.testing.runner.workbench.common.WorkbenchException;
import at.hl7.testing.runner.workbench.validate.StubBackends;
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
 * The fixtures of a suite (ADR-0038): one list, who uses each, whether each is valid against the profiles it claims with the
 * IGs of the suite, read together with what the author means it to be – and the gate every fixture passes.
 */
class FixturesTest {

    /** A validator that rejects what contains {@code INVALID}, and keeps what it was asked. */
    static final StubBackends.Behaviour BY_MARKER = request -> request.resource().text().contains("INVALID")
            ? new ValidationResult(List.of(new ValidationResult.Issue(ValidationResult.Severity.ERROR, "Patient.name",
            "name must not be INVALID")))
            : new ValidationResult(List.of());

    @TempDir
    Path workspace;
    @TempDir
    Path cache;
    StubBackends backends = new StubBackends().withManaged();
    WorkbenchFixture fixture;
    Fixtures fixtures;
    Path root;
    Path scripts;
    Path examples;

    @BeforeEach
    void start() {
        backends.managed = BY_MARKER;
        fixture = new WorkbenchFixture(workspace, cache, backends, List.of(), null);
        fixtures = fixture.workbench.fixtures();
        fixture.workbench.igs().create(new IgEntry("example", "Example", IgSource.ofPackage("example.ig#1.0.0"), null, null));
        fixture.workbench.suites().create(new Suite("s1", "s1", "R4", List.of("example"), null, null));
        root = fixture.workbench.workspace().root().resolve("s1");
        scripts = root.resolve("Test_Scripts");
        examples = root.resolve("Example_Instances");
        Samples.write(examples, "Patient-pat-1.json", Samples.PATIENT);
        Samples.write(examples, "Patient-unused.json", "{\"resourceType\":\"Patient\",\"id\":\"unused\"}");
        Samples.write(examples, "JSONPatch-p.json", "[{\"op\":\"replace\",\"path\":\"/active\",\"value\":false}]");
        Samples.write(scripts, "TestScript-good.json", Samples.testScript("good", "Patient/pat-1", null));
    }

    @AfterEach
    void stop() {
        fixture.close();
    }

    static SaveFixture save(String name, String text) {
        return new SaveFixture(name, text, false, null, null, null);
    }

    static WorkbenchException.Kind kindOf(Throwable e) {
        return ((WorkbenchException) e).kind();
    }

    FixtureEntry entry(String file) {
        return fixtures.list("s1").stream().filter(e -> e.file().equals(file)).findFirst().orElseThrow();
    }

    // ---- the list

    @Test
    void theListShowsEveryFileWithWhatItIsAndWhoUsesIt() {
        List<FixtureEntry> entries = fixtures.list("s1");

        assertThat(entries).extracting(FixtureEntry::file).containsExactly("JSONPatch-p.json", "Patient-pat-1.json",
                "Patient-unused.json");
        FixtureEntry patient = entry("Patient-pat-1.json");
        assertThat(patient.resourceType()).isEqualTo("Patient");
        assertThat(patient.resourceId()).isEqualTo("pat-1");
        assertThat(patient.unused()).isFalse();
        assertThat(patient.usedBy()).singleElement().satisfies(use -> {
            assertThat(use.testScript()).isEqualTo("TestScript-good.json");
            assertThat(use.fixtureId()).isEqualTo("patient");
            assertThat(use.places()).containsExactly("Test 'create', action 1: sourceId");
        });
        assertThat(patient.versions()).containsExactly("R4");
        assertThat(patient.expectation()).isEqualTo("valid");
        assertThat(entry("Patient-unused.json").unused()).as("shown, not an error").isTrue();
        assertThat(entry("Patient-unused.json").problems()).isEmpty();
    }

    @Test
    void aFileThatIsNoResourceIsListedWithTheReasonAndIsNotAnError() {
        FixtureEntry patch = entry("JSONPatch-p.json");

        assertThat(patch.resourceType()).isNull();
        assertThat(patch.problems()).singleElement().asString().contains("no resourceType").contains("not validated");
    }

    @Test
    void theProfilesAFixtureClaimsAreListed() {
        Samples.write(examples, "Patient-claims.json", "{\"resourceType\":\"Patient\",\"id\":\"c\",\"meta\":{\"profile\":["
                + "\"" + WorkbenchFixture.EXAMPLE_PATIENT + "\"]}}");
        Samples.write(examples, "Patient-claims-xml.xml", "<Patient xmlns=\"http://hl7.org/fhir\"><id value=\"cx\"/>"
                + "<meta><profile value=\"" + WorkbenchFixture.EXAMPLE_PATIENT + "\"/></meta></Patient>");

        assertThat(entry("Patient-claims.json").claims()).containsExactly(WorkbenchFixture.EXAMPLE_PATIENT);
        FixtureEntry xml = entry("Patient-claims-xml.xml");
        assertThat(xml.format()).isEqualTo("xml");
        assertThat(xml.resourceId()).isEqualTo("cx");
        assertThat(xml.claims()).containsExactly(WorkbenchFixture.EXAMPLE_PATIENT);
    }

    @Test
    void aFileNameThatDoesNotMatchItsResourceTypeIsSaidBecauseTheRunnerFindsFixturesByName() {
        Samples.write(examples, "Observation-wrong.json", "{\"resourceType\":\"Patient\",\"id\":\"w\"}");

        assertThat(entry("Observation-wrong.json").problems()).singleElement().asString()
                .contains("does not start with the resource type Patient-");
    }

    @Test
    void aFixtureUsedByTestScriptsOfDifferentFhirVersionsIsAFinding() {
        fixture.workbench.suites().create(new Suite("auto", "auto", "AUTO", List.of(), null, null));
        Path auto = fixture.workbench.workspace().root().resolve("auto");
        Samples.write(auto.resolve("Example_Instances"), "Patient-pat-1.json", Samples.PATIENT);
        Samples.write(auto.resolve("Test_Scripts"), "TestScript-r4.json", Samples.testScript("r4", "Patient/pat-1",
                "http://example.org/StructureDefinition/x"));
        Samples.write(auto.resolve("Test_Scripts"), "TestScript-r5.json", Samples.testScript("r5", "Patient/pat-1", null)
                .replace("\"warningOnly\":false", "\"warningOnly\":false,\"stopTestOnFail\":false"));

        FixtureEntry entry = fixtures.list("auto").getFirst();

        assertThat(entry.versions()).containsExactly("R4", "R5");
        assertThat(entry.problems()).singleElement().asString().contains("FHIR R4 and R5", "make one per version");
    }

    // ---- reading and checking

    @Test
    void aFixtureIsReadAsItIs() {
        FixtureDetail detail = fixtures.read("s1", "Patient-pat-1.json");

        assertThat(detail.text()).isEqualTo(Samples.PATIENT);
        assertThat(detail.writable()).isTrue();
        assertThat(detail.entry().usedBy()).hasSize(1);
        assertThatThrownBy(() -> fixtures.read("s1", "Patient-nope.json"))
                .satisfies(e -> assertThat(kindOf(e)).isEqualTo(WorkbenchException.Kind.NOT_FOUND));
    }

    @Test
    void aFixtureIsValidatedAgainstTheProfileItClaimsWithTheIgsOfTheSuite() {
        String text = "{\"resourceType\":\"Patient\",\"id\":\"c\",\"meta\":{\"profile\":[\"" + WorkbenchFixture.EXAMPLE_PATIENT
                + "\"]}}";

        FixtureCheck check = fixtures.check("s1", new CheckFixture("Patient-c.json", text, null, null));

        assertThat(check.state()).isEqualTo("valid");
        assertThat(check.claims()).containsExactly(WorkbenchFixture.EXAMPLE_PATIENT);
        assertThat(check.validations()).singleElement().satisfies(v -> assertThat(v.profile())
                .isEqualTo(WorkbenchFixture.EXAMPLE_PATIENT));
        assertThat(backends.requests).singleElement().satisfies(request -> {
            assertThat(request.profile()).isEqualTo(WorkbenchFixture.EXAMPLE_PATIENT);
            assertThat(request.igs()).containsExactly("example.ig#1.0.0");
        });
    }

    @Test
    void aFixtureThatClaimsNoProfileIsValidatedAgainstTheBaseSpecification() {
        fixtures.check("s1", new CheckFixture(null, Samples.PATIENT, null, null));

        assertThat(backends.requests).singleElement().satisfies(request -> assertThat(request.profile()).isNull());
    }

    @Test
    void aFixtureIsOneValidationPerClaimedProfileAndInvalidAgainstAnyIsInvalid() {
        String text = "{\"resourceType\":\"Patient\",\"id\":\"c\",\"name\":[{\"family\":\"INVALID\"}],\"meta\":{\"profile\":["
                + "\"" + WorkbenchFixture.EXAMPLE_PATIENT + "\",\"http://hl7.org/fhir/StructureDefinition/Patient\"]}}";

        FixtureCheck check = fixtures.check("s1", new CheckFixture(null, text, null, null));

        assertThat(check.validations()).hasSize(2);
        assertThat(check.state()).isEqualTo("invalid");
        assertThat(check.savable()).isFalse();
        assertThat(check.findings()).isNotEmpty().allSatisfy(f -> assertThat(f).startsWith("Invalid against"));
    }

    @Test
    void whenNoValidatorCanAnswerTheFixtureIsNotValidatedAndStillSavable() {
        backends.managedConfigured = false;

        FixtureCheck check = fixtures.check("s1", new CheckFixture(null, Samples.PATIENT, null, null));

        assertThat(check.state()).isEqualTo("not-validated");
        assertThat(check.savable()).isTrue();
        assertThat(check.findings()).isEmpty();
    }

    @Test
    void aFixtureMeantToBeInvalidIsNotFlaggedForItAndOneThatIsValidThoughMeantNotToBeIs() {
        String invalid = "{\"resourceType\":\"Patient\",\"id\":\"n\",\"name\":[{\"family\":\"INVALID\"}]}";

        FixtureCheck asMeant = fixtures.check("s1", new CheckFixture(null, invalid, null, "invalid"));
        FixtureCheck acceptedThoughMeantInvalid = fixtures.check("s1", new CheckFixture(null, Samples.PATIENT, null,
                "invalid"));

        assertThat(asMeant.state()).isEqualTo("invalid");
        assertThat(asMeant.findings()).as("invalid is what it was meant to be").isEmpty();
        assertThat(asMeant.savable()).isTrue();
        assertThat(acceptedThoughMeantInvalid.state()).isEqualTo("valid");
        assertThat(acceptedThoughMeantInvalid.findings()).singleElement().asString()
                .contains("Marked as meant to be invalid", "the validator accepts it");
        assertThat(acceptedThoughMeantInvalid.savable()).isTrue();
    }

    @Test
    void whatIsNoJsonOrXmlIsAProblemOfTheFileAndNothingIsValidated() {
        FixtureCheck broken = fixtures.check("s1", new CheckFixture("Patient-x.json", "{ not json", null, null));
        FixtureCheck doctype = fixtures.check("s1", new CheckFixture("Patient-x.xml",
                "<!DOCTYPE x [<!ENTITY e SYSTEM \"file:///etc/passwd\">]><Patient xmlns=\"http://hl7.org/fhir\"/>", null,
                null));

        assertThat(broken.problems()).singleElement().asString().startsWith("It is no valid JSON");
        assertThat(broken.savable()).isFalse();
        assertThat(doctype.problems()).singleElement().asString().startsWith("It is no valid XML");
        assertThat(backends.requests).isEmpty();
    }

    @Test
    void theExpectationOfAFileIsTheStoredMarkUnlessTheCallerSaysOtherwise() {
        fixtures.expect("s1", "Patient-unused.json", new FixtureExpectation("invalid", "A negative example"));

        FixtureCheck stored = fixtures.check("s1", new CheckFixture("Patient-unused.json", null, null, null));
        FixtureCheck overridden = fixtures.check("s1", new CheckFixture("Patient-unused.json", null, null, "valid"));

        assertThat(stored.expectation()).isEqualTo("invalid");
        assertThat(stored.reason()).isEqualTo("A negative example");
        assertThat(overridden.expectation()).isEqualTo("valid");
    }

    // ---- saving

    @Test
    void aFixtureIsAddedUnderItsNameAfterTheGateAndIsWrittenAsItIs() throws IOException {
        String text = "{\n  \"resourceType\": \"Patient\",\n  \"id\": \"new\"\n}\n";

        SavedFixture saved = fixtures.add("s1", save("Patient-new.json", text));

        assertThat(saved.file()).isEqualTo("Patient-new.json");
        assertThat(saved.check().state()).isEqualTo("valid");
        assertThat(Files.readString(examples.resolve("Patient-new.json"))).isEqualTo(text);
    }

    @Test
    void aFileThatExistsIsReplacedOnlyByARequestThatSaysSo() throws IOException {
        assertThatThrownBy(() -> fixtures.add("s1", save("Patient-pat-1.json", "{\"resourceType\":\"Patient\"}")))
                .satisfies(e -> assertThat(kindOf(e)).isEqualTo(WorkbenchException.Kind.CONFLICT));
        fixtures.add("s1", new SaveFixture("Patient-pat-1.json", "{\"resourceType\":\"Patient\",\"id\":\"pat-1\"}", true,
                null, null, null));

        assertThat(Files.readString(examples.resolve("Patient-pat-1.json"))).doesNotContain("Muster");
    }

    @Test
    void aFixtureThatIsInvalidThoughMeantToBeValidIsNotWrittenAndTheFindingSaysWhy() {
        assertThatThrownBy(() -> fixtures.add("s1", save("Patient-bad.json",
                "{\"resourceType\":\"Patient\",\"id\":\"b\",\"name\":[{\"family\":\"INVALID\"}]}")))
                .isInstanceOfSatisfying(WorkbenchException.class, e -> {
                    assertThat(e.kind()).isEqualTo(WorkbenchException.Kind.CHECK_FAILED);
                    assertThat(e.problems()).singleElement().asString().startsWith("Invalid against the base specification")
                            .contains("name must not be INVALID");
                });
        assertThat(examples.resolve("Patient-bad.json")).doesNotExist();
    }

    @Test
    void aFixtureMeantToBeInvalidIsWrittenAndMarkedInTheWorkspaceFile() throws IOException {
        String invalid = "{\"resourceType\":\"Patient\",\"id\":\"n\",\"name\":[{\"family\":\"INVALID\"}]}";

        assertThatThrownBy(() -> fixtures.add("s1", new SaveFixture("Patient-neg.json", invalid, false, null, "invalid",
                null))).hasMessageContaining("Say why");
        fixtures.add("s1", new SaveFixture("Patient-neg.json", invalid, false, null, "invalid", "A negative example"));

        assertThat(examples.resolve("Patient-neg.json")).exists();
        assertThat(entry("Patient-neg.json").expectation()).isEqualTo("invalid");
        assertThat(entry("Patient-neg.json").reason()).isEqualTo("A negative example");
        assertThat(Files.readString(fixture.workbench.workspace().file())).contains("fixtures:", "suite: s1",
                "file: Patient-neg.json", "expectation: invalid");
        assertThat(Files.readString(examples.resolve("Patient-neg.json"))).as("the resource carries no mark")
                .isEqualTo(invalid);
    }

    @Test
    void theMarkGoesWhenTheFixtureIsExpectedValidAgain() {
        fixtures.expect("s1", "Patient-unused.json", new FixtureExpectation("invalid", "negative"));

        FixtureEntry unmarked = fixtures.expect("s1", "Patient-unused.json", new FixtureExpectation("valid", null));

        assertThat(unmarked.expectation()).isEqualTo("valid");
        assertThat(unmarked.reason()).isNull();
    }

    @Test
    void aNameThatIsNoFixtureNameOrWhoseFormatDiffersFromTheTextIsRefused() {
        for (String name : new String[]{"../Patient-x.json", "Patient.json", "a/Patient-x.json", "Patient-x.txt"}) {
            assertThatThrownBy(() -> fixtures.add("s1", save(name, Samples.PATIENT))).as(name)
                    .satisfies(e -> assertThat(kindOf(e)).isEqualTo(WorkbenchException.Kind.VALIDATION));
        }
        assertThatThrownBy(() -> fixtures.add("s1", save("Patient-x.xml", Samples.PATIENT)))
                .hasMessageContaining("ends in .xml, the text is json");
    }

    @Test
    void anEditReplacesTheFileItNames() throws IOException {
        fixtures.replace("s1", "Patient-unused.json", save("ignored-for-an-edit.json",
                "{\"resourceType\":\"Patient\",\"id\":\"unused\",\"active\":true}"));

        assertThat(Files.readString(examples.resolve("Patient-unused.json"))).contains("\"active\":true");
        assertThat(examples.resolve("ignored-for-an-edit.json")).doesNotExist();
        assertThatThrownBy(() -> fixtures.replace("s1", "Patient-nope.json", save("x", Samples.PATIENT)))
                .satisfies(e -> assertThat(kindOf(e)).isEqualTo(WorkbenchException.Kind.NOT_FOUND));
    }

    // ---- deleting

    @Test
    void aFixtureThatIsUsedIsNotDeletedWithoutForceAndTheConflictNamesWhatBreaks() {
        assertThatThrownBy(() -> fixtures.delete("s1", "Patient-pat-1.json", false))
                .isInstanceOfSatisfying(WorkbenchException.class, e -> {
                    assertThat(e.kind()).isEqualTo(WorkbenchException.Kind.CONFLICT);
                    assertThat(e.getMessage()).contains("TestScript-good.json", "No Example Instance found");
                    assertThat(e.problems()).singleElement().asString().contains("fixture 'patient'")
                            .contains("Test 'create', action 1: sourceId");
                });
        assertThat(examples.resolve("Patient-pat-1.json")).exists();

        fixtures.delete("s1", "Patient-pat-1.json", true);

        assertThat(examples.resolve("Patient-pat-1.json")).doesNotExist();
        CheckedTestScript afterwards = fixture.workbench.testScripts().check("s1", new CheckTestScript(
                "TestScript-good.json", null));
        assertThat(afterwards.problems()).singleElement().asString().startsWith("No Example Instance found");
    }

    @Test
    void aFixtureNobodyUsesIsDeletedAndItsMarkWithIt() throws IOException {
        fixtures.expect("s1", "Patient-unused.json", new FixtureExpectation("invalid", "negative"));

        fixtures.delete("s1", "Patient-unused.json", false);

        assertThat(examples.resolve("Patient-unused.json")).doesNotExist();
        assertThat(Files.readString(fixture.workbench.workspace().file())).doesNotContain("Patient-unused.json");
    }
}
