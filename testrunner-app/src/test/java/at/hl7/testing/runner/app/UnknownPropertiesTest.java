package at.hl7.testing.runner.app;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.source.ConfigurationPropertySources;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.Environment;
import org.springframework.core.env.SimpleCommandLinePropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.env.SystemEnvironmentPropertySource;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.FileSystemResource;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

class UnknownPropertiesTest {

    private final StandardEnvironment environment = new StandardEnvironment();

    @Test
    void aMisspelledPropertyOfTheCommandLineIsNamedWithTheOnesThereAre() {
        UnknownProperties unknown = UnknownProperties.of(commandLine("--testrunner.select.testscript=p0",
                "--testrunner.fhir-sever.base-url=http://server/fhir", "--testrunner.fhir-sever.headers.X=y",
                "--testrunner.exit-on-skips=any", "--logging.level.root=INFO"));

        assertThat(unknown.elsewhere()).isEmpty();
        assertThat(unknown.onCommandLine()).satisfiesExactlyInAnyOrder(
                select -> assertThat(select).isEqualTo(
                        "testrunner.select.testscript: unknown property, testrunner.select has: test-scripts, tests"),
                server -> assertThat(server).startsWith("testrunner.fhir-sever: unknown property, testrunner has: ")
                        .contains("fhir-server"),
                exit -> assertThat(exit).startsWith("testrunner.exit-on-skips: unknown property")
                        .contains("exit-on-skip"));
    }

    @Test
    void anUnknownPropertyOfAFileIsNamedWithItsPlace() throws Exception {
        yaml("""
                testrunner:
                  suites:
                    - base-dir: testdata/r4
                      fhir-versoin: R4
                """);

        UnknownProperties unknown = UnknownProperties.of(environment);

        assertThat(unknown.onCommandLine()).isEmpty();
        assertThat(unknown.elsewhere()).singleElement().asString()
                .startsWith("testrunner.suites[0].fhir-versoin: unknown property (")
                .contains("4:21", "testrunner.suites[0] has: ", "fhir-version");
    }

    @Test
    void everyWayToWriteAKnownPropertyIsKnown() throws Exception {
        yaml("""
                testrunner:
                  fhirServer:
                    baseUrl: http://server/fhir
                    headers: {X-Api-Key: k, "[x.dotted]": v}
                  suites:
                    - base-dir: testdata/r4
                      igs: []
                      fhir-servers:
                        "1": {base-url: "http://one/fhir"}
                    - base-dir: testdata/r5
                  execution:
                    timeout:
                  reporting:
                    formats: [junit, summary, json]
                """);
        environment.getPropertySources().addFirst(new SystemEnvironmentPropertySource("systemEnvironment-test", Map.of(
                "TESTRUNNER_FHIRSERVER_BASEURL", "http://other/fhir", "TESTRUNNER_VALIDATION_JVMARGUMENTS", "-Xmx2g",
                "TESTRUNNER_VALIDATION_SERVER_STARTUPTIMEOUT", "1m")));

        UnknownProperties unknown = UnknownProperties.of(commandLine("--testrunner.reporting.formats=junit",
                "--testrunner.suites[0].base-dir=testdata/other", "--testrunner.mode=check",
                "--testrunner.exit-on-skip=any", "--testrunner.shutdown-grace=5s", "--testrunner.run-on-startup=true"));

        assertThat(unknown.onCommandLine()).isEmpty();
        assertThat(unknown.elsewhere()).as("lists the command line replaces are no unknown properties").isEmpty();
    }

    /** The files of the project and the defaults in the jar are read by people as examples. */
    @Test
    void theConfigurationsOfTheProjectHaveNoUnknownProperty() throws Exception {
        List<Path> files;
        try (Stream<Path> found = Files.list(Path.of("..", "config"))) {
            files = Stream.concat(found, Stream.of(Path.of("src/main/resources/application.yml"))).toList();
        }
        for (Path file : files) {
            StandardEnvironment of = new StandardEnvironment();
            new YamlPropertySourceLoader().load(file.toString(), new FileSystemResource(file))
                    .forEach(of.getPropertySources()::addLast);
            of.getSystemProperties().put("VALIDATOR_JAR", "validator_cli.jar");
            assertThat(UnknownProperties.of(of)).as(file.toString())
                    .isEqualTo(new UnknownProperties(List.of(), List.of()));
        }
    }

    private Environment commandLine(String... args) {
        environment.getPropertySources().addFirst(new SimpleCommandLinePropertySource(args));
        ConfigurationPropertySources.attach(environment);
        return environment;
    }

    private void yaml(String text) throws Exception {
        new YamlPropertySourceLoader().load("run.yml", new ByteArrayResource(text.getBytes(StandardCharsets.UTF_8)))
                .forEach(environment.getPropertySources()::addLast);
    }
}
