package at.hl7.testing.runner.workbench.ig;

import at.hl7.testing.runner.workbench.WorkbenchFixture;
import at.hl7.testing.runner.workbench.common.WorkbenchException;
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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * IG entries of a workspace, checked as a run would resolve them (ADR-0036). The IGs are two of the tests' own –
 * {@code example.ig} and {@code other.ig} – from a registry of their own; nothing here is AT Core.
 */
class IgEntriesTest {

    @TempDir
    Path workspace;
    @TempDir
    Path cache;
    WorkbenchFixture fixture;
    IgEntries igs;

    @BeforeEach
    void start() {
        fixture = new WorkbenchFixture(workspace, cache);
        igs = fixture.workbench.igs();
    }

    @AfterEach
    void stop() {
        fixture.close();
    }

    static IgEntry entry(String id, IgSource source) {
        return new IgEntry(id, id, source, null, null);
    }

    @Test
    void aPackageIsCheckedAsARunWouldResolveIt() {
        igs.create(entry("example", IgSource.ofPackage("example.ig#1.0.0")));

        IgCheck check = igs.check("example");

        assertThat(check.resolved()).isTrue();
        assertThat(check.problems()).isEmpty();
        assertThat(check.kind()).isEqualTo("package");
        assertThat(check.name()).isEqualTo("example.ig");
        assertThat(check.version()).isEqualTo("1.0.0");
        assertThat(check.origin()).as("downloaded now").isEqualTo("registry");
        assertThat(check.checksum()).isEqualTo("verified");
        assertThat(check.fhirVersions()).containsExactly("4.0.1");
        assertThat(check.profileCount()).isEqualTo(2);
        assertThat(check.moving()).isFalse();
        assertThat(check.warnings()).isEmpty();
        assertThat(cache.resolve("example.ig#1.0.0/package/package.json")).as("into the shared cache").exists();
    }

    @Test
    void asecondCheckComesFromTheCacheWithoutDownloading() {
        igs.create(entry("example", IgSource.ofPackage("example.ig#1.0.0")));
        igs.check("example");
        int requests = fixture.packages.requests().size();

        IgCheck again = igs.check("example");

        assertThat(again.origin()).isEqualTo("cache");
        assertThat(again.checksum()).isEqualTo("not-checked");
        assertThat(fixture.packages.requests()).hasSize(requests);
    }

    @Test
    void theProfilesAnIgDefinesAreListedWithTheirCanonicalUrls() {
        igs.create(entry("example", IgSource.ofPackage("example.ig#1.0.0")));

        assertThat(igs.profiles("example")).extracting(IgProfileView::url, IgProfileView::type, IgProfileView::kind,
                        IgProfileView::derivation)
                .containsExactlyInAnyOrder(
                        org.assertj.core.groups.Tuple.tuple(WorkbenchFixture.EXAMPLE_PATIENT, "Patient", "resource",
                                "constraint"),
                        org.assertj.core.groups.Tuple.tuple(WorkbenchFixture.EXAMPLE_ADDRESS, "Address", "complex-type",
                                "constraint"));
    }

    @Test
    void aPackageThatDoesNotExistIsShownAsAProblemNotAnException() {
        igs.create(entry("ghost", IgSource.ofPackage("ghost.ig#9.9.9")));

        IgCheck check = igs.check("ghost");

        assertThat(check.resolved()).isFalse();
        assertThat(check.problems()).isNotEmpty();
        assertThat(check.profileCount()).isZero();
    }

    @Test
    void aFolderIsALocalCopyWithTheDriftWarning() throws IOException {
        WorkbenchFixture.writeIgFolder(workspace.resolve("Profiles"), "http://local.example.org/StructureDefinition/p");
        igs.create(entry("local", IgSource.ofPath("Profiles")));

        IgCheck check = igs.check("local");

        assertThat(check.kind()).isEqualTo("folder");
        assertThat(check.localCopy()).isTrue();
        assertThat(check.version()).isNull();
        assertThat(check.checksum()).isEqualTo("not-checked");
        assertThat(check.warnings()).anyMatch(w -> w.contains("drift"));
        assertThat(check.profileCount()).isEqualTo(1);
    }

    @Test
    void aFolderOutsideTheWorkspaceIsEnteredAsAnAbsolutePathAndStoredAsOne(@TempDir Path outside) throws IOException {
        WorkbenchFixture.writeIgFolder(outside, "http://local.example.org/StructureDefinition/p");

        IgEntry created = igs.create(entry("outside", IgSource.ofPath(outside.toString())));

        assertThat(created.source().path()).isEqualTo(outside.toAbsolutePath().normalize().toString());
        assertThat(igs.check("outside").resolved()).isTrue();
    }

    @Test
    void aRelativePathThatLeavesTheWorkspaceIsRefused() {
        assertThatThrownBy(() -> igs.create(entry("bad", IgSource.ofPath("../elsewhere"))))
                .isInstanceOfSatisfying(WorkbenchException.class, e -> {
                    assertThat(e.kind()).isEqualTo(WorkbenchException.Kind.VALIDATION);
                    assertThat(e.getMessage()).contains("below the workspace");
                });
    }

    @Test
    void aUrlIsNoSourceOfAnIg() {
        assertThatThrownBy(() -> igs.create(entry("url", IgSource.ofPackage("https://example.org/ig.tgz"))))
                .isInstanceOfSatisfying(WorkbenchException.class, e -> assertThat(e.getMessage())
                        .contains("no package id with version").contains("a URL is not accepted"));
    }

    @Test
    void anEntryNeedsExactlyOneSourceAnIdAndAName() {
        assertThatThrownBy(() -> igs.create(new IgEntry("x y", " ", new IgSource("a#1", "b"), "R9", null)))
                .isInstanceOfSatisfying(WorkbenchException.class, e -> assertThat(e.problems()).hasSize(4));
        assertThatThrownBy(() -> igs.create(entry("none", new IgSource(null, null))))
                .isInstanceOf(WorkbenchException.class);
    }

    @Test
    void anEntryWithoutAnIdGetsOneFromItsNameThatIsUnique() {
        IgEntry first = igs.create(new IgEntry(null, "Example IG", IgSource.ofPackage("example.ig#1.0.0"), null, null));
        IgEntry second = igs.create(new IgEntry(null, "Example IG", IgSource.ofPackage("example.ig#2.0.0"), null, null));

        assertThat(first.id()).isEqualTo("example-ig");
        assertThat(second.id()).isEqualTo("example-ig-2");
    }

    @Test
    void anIdThatExistsIsAConflictAndAnIdThatDoesNotIsNotFound() {
        igs.create(entry("example", IgSource.ofPackage("example.ig#1.0.0")));

        assertThatThrownBy(() -> igs.create(entry("example", IgSource.ofPackage("other.ig#1.0.0"))))
                .isInstanceOfSatisfying(WorkbenchException.class, e -> assertThat(e.kind())
                        .isEqualTo(WorkbenchException.Kind.CONFLICT));
        assertThatThrownBy(() -> igs.get("missing")).isInstanceOfSatisfying(WorkbenchException.class,
                e -> assertThat(e.kind()).isEqualTo(WorkbenchException.Kind.NOT_FOUND));
    }

    @Test
    void anEntryIsChangedByItsIdAndTheIdCannotChange() {
        igs.create(entry("example", IgSource.ofPackage("example.ig#1.0.0")));

        IgEntry changed = igs.update("example", new IgEntry("example", "Renamed", IgSource.ofPackage("example.ig#2.0.0"),
                "R5", "a note"));

        assertThat(igs.get("example")).isEqualTo(changed);
        assertThat(changed.fhirVersion()).isEqualTo("R5");
        assertThatThrownBy(() -> igs.update("example", entry("other", IgSource.ofPackage("other.ig#1.0.0"))))
                .isInstanceOf(WorkbenchException.class).hasMessageContaining("cannot change");
    }

    @Test
    void anEntryThatASuiteUsesCannotBeDeleted() {
        igs.create(entry("example", IgSource.ofPackage("example.ig#1.0.0")));
        fixture.workbench.suites().create(new Suite("s", "suites/s", null, java.util.List.of("example"), null, null));

        assertThatThrownBy(() -> igs.delete("example")).isInstanceOfSatisfying(WorkbenchException.class,
                e -> assertThat(e.getMessage()).contains("used by the suite s"));

        fixture.workbench.suites().delete("s");
        igs.delete("example");
        assertThat(igs.list()).isEmpty();
    }

    @Test
    void aFhirVersionThatDoesNotFitIsAWarningOfTheEntryAndOfTheSuite() {
        igs.create(new IgEntry("example", "Example", IgSource.ofPackage("example.ig#2.0.0"), "R4", null));
        fixture.workbench.suites().create(new Suite("r4-suite", "suites/r4", "R4", java.util.List.of("example"), null,
                null));

        IgCheck check = igs.check("example");

        assertThat(check.fhirVersions()).containsExactly("5.0.0");
        assertThat(check.warnings()).anyMatch(w -> w.contains("The entry says FHIR R4"))
                .anyMatch(w -> w.contains("The suite r4-suite is FHIR R4, the IG is for 5.0.0"));
        assertThat(check.usedBy()).containsExactly("r4-suite");
    }

    @Test
    void aReferenceThatMovesSaysWhatItIsToday() {
        fixture.packages.build("other.ig", "example/other", null, "2026-10-20T04:53:02+00:00", "20261020045302",
                WorkbenchFixture.otherIg("1.1.0"));
        igs.create(entry("current", IgSource.ofPackage("other.ig#current")));

        IgCheck check = igs.check("current");

        assertThat(check.moving()).isTrue();
        assertThat(check.origin()).isEqualTo("ci-build");
        assertThat(check.checksum()).as("a CI build has none, and the UI says so").isEqualTo("absent");
        assertThat(check.warnings()).anyMatch(w -> w.contains("No checksum was verified"))
                .anyMatch(w -> w.contains("'current' moves"));
    }
}
