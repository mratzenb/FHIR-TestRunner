package at.hl7.testing.runner.workbench.suite;

import at.hl7.testing.runner.workbench.WorkbenchFixture;
import at.hl7.testing.runner.workbench.common.WorkbenchException;
import at.hl7.testing.runner.workbench.ig.IgEntries;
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
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Suites and the IGs bound to them (ADR-0032, ADR-0036): the IG entries a suite uses become its {@code igs}. */
class SuitesTest {

    @TempDir
    Path workspace;
    @TempDir
    Path cache;
    WorkbenchFixture fixture;
    Suites suites;
    IgEntries igs;

    @BeforeEach
    void start() {
        fixture = new WorkbenchFixture(workspace, cache);
        suites = fixture.workbench.suites();
        igs = fixture.workbench.igs();
        igs.create(new IgEntry("example-1", "Example 1", IgSource.ofPackage("example.ig#1.0.0"), null, null));
        igs.create(new IgEntry("example-2", "Example 2", IgSource.ofPackage("example.ig#2.0.0"), null, null));
        igs.create(new IgEntry("other", "Other", IgSource.ofPackage("other.ig#1.0.0"), null, null));
    }

    @AfterEach
    void stop() {
        fixture.close();
    }

    static Suite suite(String name, String version, String... igs) {
        return new Suite(name, "suites/" + name, version, List.of(igs), null, null);
    }

    @Test
    void aSuiteIsAFolderWithAFhirVersionAndIgs() throws IOException {
        Files.createDirectories(workspace.resolve("suites/a"));

        SuiteView created = suites.create(suite("a", "r4", "example-1", "other"));

        assertThat(created.name()).isEqualTo("a");
        assertThat(created.path()).as("relative where it is inside the workspace").isEqualTo("suites/a");
        assertThat(created.exists()).isTrue();
        assertThat(created.fhirVersion()).isEqualTo("R4");
        assertThat(created.igs()).containsExactly("example-1", "other");
        assertThat(suites.list()).containsExactly(created);
    }

    @Test
    void theWorkbenchMayWriteInASuiteBelowTheWorkspaceAndSaysItMayNotInOneOutsideIt(@TempDir Path outside) {
        SuiteView inside = suites.create(suite("in", "r4"));
        SuiteView external = suites.create(new Suite("out", outside.toString(), "R4", List.of(), null, null));

        assertThat(inside.writable()).isTrue();
        assertThat(external.writable()).as("ADR-0031: a suite outside the workspace is read, never written").isFalse();
        assertThat(suites.list()).extracting(SuiteView::name, SuiteView::writable).containsExactlyInAnyOrder(
                org.assertj.core.groups.Tuple.tuple("in", true), org.assertj.core.groups.Tuple.tuple("out", false));
    }

    @Test
    void aSuiteWithoutANameIsNamedAfterItsFolderAndMayNotExistYet() {
        SuiteView created = suites.create(new Suite(null, "suites/New-Suite", null, null, null, null));

        assertThat(created.name()).isEqualTo("new-suite");
        assertThat(created.exists()).isFalse();
        assertThat(created.fhirVersion()).isEqualTo("AUTO");
    }

    @Test
    void aSuiteIsNotAcceptableWithAnUnknownIgServerOrVersion() {
        assertThatThrownBy(() -> suites.create(new Suite("s", "suites/s", "R9", List.of("nope", "other", "other"),
                "no-server", null))).isInstanceOfSatisfying(WorkbenchException.class, e -> assertThat(e.problems())
                .anyMatch(p -> p.contains("R9"))
                .anyMatch(p -> p.contains("There is no IG entry 'nope'"))
                .anyMatch(p -> p.contains("'other' is listed twice"))
                .anyMatch(p -> p.contains("There is no server 'no-server'")));
    }

    @Test
    void aSuiteMapsTheDestinationsOfItsTestScriptsToServersAndTheMappingSurvivesTheFile() {
        fixture.workbench.servers().create(server("one"));
        fixture.workbench.servers().create(server("two"));

        SuiteView created = suites.create(new Suite("multi", "suites/multi", "R4", List.of(), "one", null,
                Map.of(2, "two", 1, "one")));

        assertThat(created.fhirServers()).containsExactly(Map.entry(1, "one"), Map.entry(2, "two"));
        assertThat(suites.get("multi").fhirServers()).isEqualTo(created.fhirServers());
        assertThat(workspace.resolve(".workbench/workbench.yml")).content().contains("fhirServers:").contains("\"1\": one")
                .contains("\"2\": two");
        assertThat(suites.setIgs("multi", List.of("other")).suite()).isEqualTo("multi");
        assertThat(suites.get("multi").fhirServers()).as("binding an IG leaves the mapping alone").hasSize(2);
        assertThat(suites.usingServer("two")).extracting(SuiteView::name).as("a destination uses a server too")
                .containsExactly("multi");
        suites.update("multi", new Suite("multi", "suites/multi", "R4", List.of(), "one", null));
        assertThat(suites.get("multi").fhirServers()).as("what the update says is what is kept").isEmpty();
    }

    @Test
    void aMappingNamesDestinationsThatExistAndServersThatExist() {
        fixture.workbench.servers().create(server("one"));

        assertThatThrownBy(() -> suites.create(new Suite("s", "suites/s", "R4", List.of(), null, null,
                Map.of(0, "one", 2, "ghost", 99, "one")))).isInstanceOfSatisfying(WorkbenchException.class,
                e -> assertThat(e.problems())
                        .anyMatch(p -> p.contains("a number from 1 to 20") && p.contains("not 0"))
                        .anyMatch(p -> p.contains("There is no server 'ghost' for destination 2"))
                        .anyMatch(p -> p.contains("not 99")));
    }

    @Test
    void aServerThatIsOnlyTheServerOfADestinationCannotBeDeleted() {
        fixture.workbench.servers().create(server("one"));
        fixture.workbench.servers().create(server("two"));
        suites.create(new Suite("multi", "suites/multi", "R4", List.of(), "one", null, Map.of(2, "two")));

        assertThatThrownBy(() -> fixture.workbench.servers().delete("two")).isInstanceOfSatisfying(WorkbenchException.class,
                e -> assertThat(e.getMessage()).contains("used by the suite multi"));
    }

    private static at.hl7.testing.runner.workbench.workspace.ServerProfile server(String id) {
        return new at.hl7.testing.runner.workbench.workspace.ServerProfile(id, id, "http://localhost:1/" + id, Map.of(),
                null, "R4", null, null);
    }

    @Test
    void theIgsOfASuiteAreResolvedAsARunWould() {
        suites.create(suite("a", "R4", "example-1", "other"));

        SuiteIgs resolved = suites.igs("a");

        assertThat(resolved.problems()).isEmpty();
        assertThat(resolved.igs()).extracting(SuiteIg::id).containsExactly("example-1", "other");
        assertThat(resolved.igs()).allSatisfy(ig -> assertThat(ig.check().resolved()).isTrue());
        assertThat(resolved.igs().getFirst().check().profileCount()).isEqualTo(2);
        assertThat(resolved.validatorCost()).contains("FHIR R4").contains("2 IGs").contains("5-7 s");
    }

    @Test
    void aSuiteWithoutIgsHasNoValidatorCost() {
        suites.create(suite("a", "R4"));

        assertThat(suites.igs("a").validatorCost()).isNull();
        assertThat(suites.igs("a").igs()).isEmpty();
    }

    @Test
    void twoSuitesMayUseTwoVersionsOfOneIg() {
        suites.create(suite("old", "R4", "example-1"));
        suites.create(suite("new", "R5", "example-2"));

        assertThat(suites.igs("old").problems()).isEmpty();
        assertThat(suites.igs("new").problems()).isEmpty();
        assertThat(suites.igs("new").igs().getFirst().check().version()).isEqualTo("2.0.0");
        assertThat(igs.check("example-1").usedBy()).containsExactly("old");
    }

    @Test
    void anIgForAnotherFhirVersionThanTheSuitePinIsAProblem() {
        suites.create(suite("a", "R4", "example-2"));

        assertThat(suites.igs("a").problems()).singleElement().asString()
                .contains("IG example.ig#2.0.0 is for FHIR 5.0.0, the suite is FHIR R4");
    }

    @Test
    void aCanonicalUrlThatTwoIgsDefineIsAmbiguous() throws IOException {
        WorkbenchFixture.writeIgFolder(workspace.resolve("Profiles"), WorkbenchFixture.EXAMPLE_PATIENT);
        igs.create(new IgEntry("local", "Local copy", IgSource.ofPath("Profiles"), null, null));
        suites.create(suite("a", "AUTO", "example-1", "local"));

        assertThat(suites.igs("a").problems()).singleElement().asString()
                .contains(WorkbenchFixture.EXAMPLE_PATIENT).contains("is defined by").contains("ambiguous");
    }

    @Test
    void anIgThatCannotBeResolvedKeepsTheSuiteFromRunningButCanBeBound() {
        igs.create(new IgEntry("ghost", "Ghost", IgSource.ofPackage("ghost.ig#9.9.9"), null, null));
        suites.create(suite("a", "AUTO"));

        SuiteIgs bound = suites.setIgs("a", List.of("ghost", "other"));

        assertThat(bound.problems()).singleElement().asString().contains("ghost.ig#9.9.9");
        assertThat(bound.igs()).extracting(ig -> ig.check().resolved()).containsExactly(false, true);
        assertThat(suites.get("a").igs()).containsExactly("ghost", "other");
    }

    @Test
    void settingTheIgsReplacesTheListAndRefusesWhatDoesNotExist() {
        suites.create(suite("a", "AUTO", "example-1"));

        suites.setIgs("a", List.of("other"));
        assertThat(suites.get("a").igs()).containsExactly("other");

        assertThatThrownBy(() -> suites.setIgs("a", List.of("other", "nope")))
                .isInstanceOf(WorkbenchException.class).hasMessageContaining("There is no IG entry 'nope'");
        assertThat(suites.get("a").igs()).as("unchanged").containsExactly("other");
    }

    @Test
    void anIgEntryThatWasRemovedByHandIsAProblemOfTheSuite() throws IOException {
        suites.create(suite("a", "AUTO", "other"));
        Path file = fixture.workbench.workspace().file();
        Files.writeString(file, Files.readString(file).replaceAll("(?s)igs:.*?suites:", "igs: []\nsuites:"));

        SuiteIgs resolved = suites.igs("a");

        assertThat(resolved.problems()).anyMatch(p -> p.contains("'other', which does not exist"));
        assertThat(resolved.igs()).singleElement().satisfies(ig -> assertThat(ig.entry()).isNull());
    }

    @Test
    void aSuiteIsChangedByItsNameAndDeleted() {
        suites.create(suite("a", "AUTO"));

        suites.update("a", new Suite("a", "suites/elsewhere", "R5", List.of("other"), null, "note"));
        assertThat(suites.get("a").path()).isEqualTo("suites/elsewhere");
        assertThat(suites.get("a").note()).isEqualTo("note");
        assertThatThrownBy(() -> suites.update("a", suite("b", "AUTO"))).hasMessageContaining("cannot change");

        suites.delete("a");
        assertThat(suites.list()).isEmpty();
        assertThatThrownBy(() -> suites.get("a")).isInstanceOfSatisfying(WorkbenchException.class,
                e -> assertThat(e.kind()).isEqualTo(WorkbenchException.Kind.NOT_FOUND));
    }
}
