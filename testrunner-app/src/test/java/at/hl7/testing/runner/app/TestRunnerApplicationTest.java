package at.hl7.testing.runner.app;

import at.hl7.testing.runner.core.engine.ConfigurationException;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

class TestRunnerApplicationTest {

    @Test
    void translatesTheShortOptions() {
        assertThat(TestRunnerApplication.translate(new String[] {"--config", "run.yml", "--novalidator", "--logging.level.root=INFO"}))
                .containsExactly("--spring.config.additional-location=file:run.yml",
                        "--testrunner.validation.enabled=false", "--logging.level.root=INFO");
        assertThat(TestRunnerApplication.translate(new String[] {"--config=classpath:dev.yml"}))
                .containsExactly("--spring.config.additional-location=classpath:dev.yml");
        assertThat(TestRunnerApplication.translate(new String[] {"--check"})).containsExactly("--testrunner.mode=check");
        assertThat(TestRunnerApplication.translate(new String[] {"--list"})).containsExactly("--testrunner.mode=list");
    }

    @Test
    void selectionOptionsAddUpToIndexedEntries() {
        assertThat(TestRunnerApplication.translate(new String[] {"--testscript=*patient*, *org*", "--test", "read",
                "--testscript", "Other", "--test=create-?", "--logging.level.root=INFO"}))
                .containsExactly("--logging.level.root=INFO",
                        "--testrunner.select.test-scripts[0]=*patient*",
                        "--testrunner.select.test-scripts[1]=*org*",
                        "--testrunner.select.test-scripts[2]=Other",
                        "--testrunner.select.tests[0]=read",
                        "--testrunner.select.tests[1]=create-?");
    }

    /** Ignored, a misspelled selection would send every TestScript to the server. */
    @Test
    void anythingThatIsNoOptionIsRefusedAllAtOnce() {
        assertThatExceptionOfType(ConfigurationException.class)
                .isThrownBy(() -> TestRunnerApplication.translate(new String[] {"--testscipt=p0", "--chek", "-check", "run.yml",
                        "--check", "--testscript"}))
                .satisfies(e -> assertThat(e.problems()).satisfiesExactly(
                        first -> assertThat(first).startsWith("Unknown argument '--testscipt=p0'; the options are ")
                                .contains("--config=<value>, --testscript=<value>, --test=<value>, --novalidator, --check, --list"),
                        second -> assertThat(second).contains("'--chek'"),
                        third -> assertThat(third).contains("'-check'"),
                        fourth -> assertThat(fourth).contains("'run.yml'"),
                        fifth -> assertThat(fifth).isEqualTo("--testscript needs a value: --testscript=<value>")));
    }

    @Test
    void theSwitchesOfSpringBootArePassedOn() {
        assertThat(TestRunnerApplication.translate(new String[] {"--debug", "--trace"})).containsExactly("--debug", "--trace");
    }
}
