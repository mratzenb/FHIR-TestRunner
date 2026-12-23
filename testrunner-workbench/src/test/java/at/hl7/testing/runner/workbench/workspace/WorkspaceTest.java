package at.hl7.testing.runner.workbench.workspace;

import at.hl7.testing.runner.workbench.common.WorkbenchException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Files only below the workspace (ADR-0031): a path with {@code ..}, an absolute path and a link out of it. */
class WorkspaceTest {

    @TempDir
    Path folder;

    @Test
    void aRelativePathBelowTheWorkspaceIsResolved() throws IOException {
        Workspace workspace = new Workspace(folder);
        Files.createDirectories(folder.resolve("suites/a"));

        assertThat(workspace.resolveInside("suites/a")).isEqualTo(workspace.root().resolve("suites/a"));
        assertThat(workspace.resolveInside("suites/./a/../b")).isEqualTo(workspace.root().resolve("suites/b"));
        assertThat(workspace.resolveInside("not/yet/there")).isEqualTo(workspace.root().resolve("not/yet/there"));
    }

    @Test
    void aPathThatLeavesTheWorkspaceIsRefused() {
        Workspace workspace = new Workspace(folder);

        for (String path : new String[]{"..", "../x", "a/../../x", "/etc/passwd"}) {
            assertThatThrownBy(() -> workspace.resolveInside(path)).as(path)
                    .isInstanceOfSatisfying(WorkbenchException.class, e -> assertThat(e.kind())
                            .isEqualTo(WorkbenchException.Kind.PATH_OUTSIDE_WORKSPACE));
        }
    }

    @Test
    void aSymbolicLinkOutOfTheWorkspaceIsRefused(@TempDir Path outside) throws IOException {
        Workspace workspace = new Workspace(folder);
        Files.createSymbolicLink(folder.resolve("link"), outside);

        assertThatThrownBy(() -> workspace.resolveInside("link"))
                .isInstanceOfSatisfying(WorkbenchException.class, e -> assertThat(e.kind())
                        .isEqualTo(WorkbenchException.Kind.PATH_OUTSIDE_WORKSPACE));
        assertThatThrownBy(() -> workspace.resolveInside("link/new/file.json"))
                .isInstanceOf(WorkbenchException.class);
    }

    @Test
    void aFolderOutsideIsOnlyLocatedByAnAbsolutePath(@TempDir Path outside) {
        Workspace workspace = new Workspace(folder);

        assertThat(workspace.locate(outside.toString())).isEqualTo(outside.normalize());
        assertThatThrownBy(() -> workspace.locate("../elsewhere")).isInstanceOf(WorkbenchException.class);
    }

    @Test
    void pathsAreStoredRelativeWhereTheyAreInsideTheWorkspace(@TempDir Path outside) {
        Workspace workspace = new Workspace(folder);

        assertThat(workspace.store(workspace.root().resolve("suites/a"))).isEqualTo("suites/a");
        assertThat(workspace.store(workspace.root())).isEqualTo(".");
        assertThat(workspace.store(outside)).isEqualTo(outside.toAbsolutePath().normalize().toString());
    }

    @Test
    void theWorkspaceFolderIsCreated() {
        Path missing = folder.resolve("new/workspace");

        Workspace workspace = new Workspace(missing);

        assertThat(workspace.root()).isDirectory();
        assertThat(workspace.file()).isEqualTo(workspace.root().resolve(".workbench/workbench.yml"));
    }
}
