package at.hl7.testing.runner.workbench.web.api;

import at.hl7.testing.runner.workbench.author.ImportedFile;
import at.hl7.testing.runner.workbench.author.TestScripts;
import jakarta.annotation.Nonnull;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Files of the workspace, read to be imported into a suite (ADR-0034): <em>Add</em> is import – upload, paste, or point at a
 * file of the workspace. The path is below the workspace and is checked as every path is (ADR-0031); only {@code .json} and
 * {@code .xml} are read, and nothing is written by reading.
 */
@RestController
@RequestMapping("/api/v1/workspace")
class WorkspaceController {

    private final TestScripts testScripts;

    WorkspaceController(@Nonnull TestScripts testScripts) {
        this.testScripts = testScripts;
    }

    @GetMapping("/files")
    @Nonnull
    ImportedFile file(@RequestParam @Nonnull String path) {
        return testScripts.importFile(path);
    }
}
