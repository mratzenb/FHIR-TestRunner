package at.hl7.testing.runner.workbench.workspace;

import at.hl7.testing.runner.workbench.common.WorkbenchException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** {@code workbench.yml}: plain YAML, the one file the workbench owns (ADR-0032). */
class WorkbenchStoreTest {

    @TempDir
    Path folder;

    @Test
    void aFreshWorkspaceHasNoEntriesAndNoFile() {
        Workspace workspace = new Workspace(folder);
        WorkbenchStore store = new WorkbenchStore(workspace);

        assertThat(store.list(Section.SERVERS)).isEmpty();
        assertThat(workspace.file()).doesNotExist();
    }

    @Test
    void entriesSurviveAWriteAndAreWrittenAsReadableYaml() throws IOException {
        Workspace workspace = new Workspace(folder);
        WorkbenchStore store = new WorkbenchStore(workspace);
        IgEntry ig = new IgEntry("example", "Example IG", IgSource.ofPackage("example.ig#2.0.0"), "R4", null);
        Suite suite = new Suite("example-r4", "suites/r4", "R4", List.of("example"), null, null);

        store.update(d -> {
            d.set(Section.SUITES, List.of(suite));
            d.set(Section.IGS, List.of(ig));
            return null;
        });

        assertThat(store.list(Section.IGS)).containsExactly(ig);
        assertThat(store.list(Section.SUITES)).containsExactly(suite);
        assertThat(Files.readString(workspace.file()))
                .as("igs before suites, as in ADR-0032; the package key is 'package'")
                .containsSubsequence("igs:", "id: example", "package: example.ig#2.0.0", "suites:",
                        "name: example-r4", "path: suites/r4");
    }

    /** The file is meant to be committed: a change of something else must not move the headers. */
    @Test
    void theHeadersOfAServerKeepTheirOrder() throws IOException {
        Workspace workspace = new Workspace(folder);
        Files.createDirectories(workspace.folder());
        Files.writeString(workspace.file(), """
                servers:
                  - id: one
                    name: One
                    baseUrl: http://localhost:8080/fhir
                    headers: {X-Tenant: a, Accept-Language: b, X-Api-Key: c, Prefer: d, Cache-Control: e, X-A: f, B: g}
                """);
        WorkbenchStore store = new WorkbenchStore(workspace);

        store.update(d -> {
            d.set(Section.SERVERS, d.list(Section.SERVERS).stream().map(server -> server.withId("two")).toList());
            return null;
        });

        assertThat(Files.readString(workspace.file())).containsSubsequence("id: two", "X-Tenant:", "Accept-Language:",
                "X-Api-Key:", "Prefer:", "Cache-Control:", "X-A:", "B:");
    }

    @Test
    void aSectionTheWorkbenchDoesNotKnowIsKept() throws IOException {
        Workspace workspace = new Workspace(folder);
        Files.createDirectories(workspace.folder());
        Files.writeString(workspace.file(), """
                validators:
                  - id: local
                    jar: /somewhere/validator_cli.jar
                servers:
                  - id: one
                    name: One
                    baseUrl: http://localhost:8080/fhir
                """);
        WorkbenchStore store = new WorkbenchStore(workspace);

        store.update(d -> {
            d.set(Section.IGS, List.of(new IgEntry("a", "A", IgSource.ofPath("Profiles"), null, null)));
            return null;
        });

        assertThat(Files.readString(workspace.file())).contains("validators:", "jar: /somewhere/validator_cli.jar",
                "id: one", "id: a");
        assertThat(store.list(Section.SERVERS)).extracting(ServerProfile::baseUrl)
                .containsExactly("http://localhost:8080/fhir");
    }

    @Test
    void aFileThatCannotBeReadIsAWorkspaceProblemNamingTheFile() throws IOException {
        Workspace workspace = new Workspace(folder);
        Files.createDirectories(workspace.folder());
        Files.writeString(workspace.file(), "servers: [unclosed");
        WorkbenchStore store = new WorkbenchStore(workspace);

        assertThatThrownBy(() -> store.list(Section.SERVERS))
                .isInstanceOfSatisfying(WorkbenchException.class, e -> {
                    assertThat(e.kind()).isEqualTo(WorkbenchException.Kind.WORKSPACE_INVALID);
                    assertThat(e.getMessage()).contains("workbench.yml");
                });
    }

    @Test
    void anOperationThatDoesNotChangeAnythingWritesNothing() {
        Workspace workspace = new Workspace(folder);
        WorkbenchStore store = new WorkbenchStore(workspace);

        store.update(d -> d.list(Section.SERVERS));

        assertThat(workspace.file()).doesNotExist();
    }

    @Test
    void theFileIsReadAfreshSoAnEditByHandIsSeen() throws IOException {
        Workspace workspace = new Workspace(folder);
        WorkbenchStore store = new WorkbenchStore(workspace);
        store.update(d -> {
            d.set(Section.SERVERS, List.of(new ServerProfile("one", "One", "http://localhost:1/fhir", Map.of(), null,
                    null, null, null)));
            return null;
        });

        Files.writeString(workspace.file(), Files.readString(workspace.file()).replace("One", "Renamed by hand"));

        assertThat(store.list(Section.SERVERS)).extracting(ServerProfile::name)
                .containsExactly("Renamed by hand");
    }
}
