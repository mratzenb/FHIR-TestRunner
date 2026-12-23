package at.hl7.testing.runner.workbench;

import at.hl7.testing.runner.core.model.FhirVersion;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class WorkbenchTest {

    @Test
    void aWorkbenchOnAFreshWorkspaceHasNothingConfiguredAndKnowsTheVersionsThatHaveAModule(@TempDir Path folder) {
        try (Workbench workbench = Workbench.create(WorkbenchConfig.of(folder.resolve("ws")))) {
            assertThat(workbench.workspace().root()).isDirectory();
            assertThat(workbench.servers().list()).isEmpty();
            assertThat(workbench.igs().list()).isEmpty();
            assertThat(workbench.suites().list()).isEmpty();
            assertThat(workbench.fhirVersions()).containsExactly(FhirVersion.R4, FhirVersion.R5);
        }
    }

    @Test
    void theDefaultsAreTheRunnersOwn(@TempDir Path folder) {
        WorkbenchConfig config = WorkbenchConfig.of(folder);

        assertThat(config.redactHeaders()).containsExactly("Authorization", "Proxy-Authorization", "Cookie", "Set-Cookie");
        assertThat(config.packages().registry().toString()).isEqualTo("https://packages.fhir.org");
        assertThat(config.evaluation().timeout().toSeconds()).isEqualTo(5);
    }
}
