package at.hl7.testing.runner.app;

import at.hl7.testing.runner.testsupport.SampleData;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

/** A configuration that keeps the application from starting: exit code 2, because 1 says that a test failed. */
@ExtendWith(OutputCaptureExtension.class)
class StartFailureIT {

    @TempDir
    Path dir;

    @Test
    void aMissingConfigurationFile(CapturedOutput output) {
        assertThat(TestRunnerApplication.run("--config=" + dir.resolve("missing.yml")))
                .isEqualTo(RunCommand.EXIT_INVALID_CONFIGURATION);
        assertThat(output).contains("missing.yml", "does not exist");
    }

    @Test
    void aConfigurationFileThatIsNoYaml(CapturedOutput output) throws Exception {
        Path file = Files.writeString(dir.resolve("broken.yml"), "testrunner:\n  suites: [\n");

        assertThat(TestRunnerApplication.run("--config=" + file)).isEqualTo(RunCommand.EXIT_INVALID_CONFIGURATION);
        assertThat(output).contains("while parsing");
    }

    @Test
    void aValueOfTheWrongType(CapturedOutput output) {
        assertThat(TestRunnerApplication.run("--check", "--testrunner.execution.parallelism=many"))
                .isEqualTo(RunCommand.EXIT_INVALID_CONFIGURATION);
        assertThat(output).contains("testrunner.execution.parallelism", "many");

        assertThat(TestRunnerApplication.run("--testrunner.mode=chek")).as("a property of the command itself")
                .isEqualTo(RunCommand.EXIT_INVALID_CONFIGURATION);
    }

    @Test
    void aMisspelledOption(CapturedOutput output) {
        assertThat(TestRunnerApplication.run("--testscipt=p0")).isEqualTo(RunCommand.EXIT_INVALID_CONFIGURATION);
        assertThat(output.getErr()).contains("Unknown argument '--testscipt=p0'");
    }

    @Test
    void timeoutsAndUrlsThatCannotBeUsedAreListedTogether(CapturedOutput output) {
        assertThat(TestRunnerApplication.run("--novalidator", "--testrunner.suites[0].base-dir=" + SampleData.r4(),
                "--testrunner.http.connect-timeout=0s", "--testrunner.http.request-timeout=0s",
                "--testrunner.fhir-server.base-url=localhost:9101/fhir",
                "--testrunner.reporting.output-dir=" + dir.resolve("results")))
                .isEqualTo(RunCommand.EXIT_INVALID_CONFIGURATION);
        assertThat(output).contains("testrunner.http.connect-timeout must be positive",
                "testrunner.http.request-timeout must be positive", "'localhost:9101/fhir' is no http(s) URL with a host");
        assertThat(dir.resolve("results")).as("nothing ran").doesNotExist();
    }

    @Test
    void anApplicationThatStartsKeepsItsExitCode() {
        assertThat(TestRunnerApplication.run("--check", "--novalidator",
                "--testrunner.suites[0].base-dir=" + SampleData.r4(),
                "--testrunner.reporting.output-dir=" + dir.resolve("results"))).isEqualTo(RunCommand.EXIT_PASSED);
    }
}
