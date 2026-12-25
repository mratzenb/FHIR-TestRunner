package at.hl7.testing.runner.core.config;

import at.hl7.testing.runner.core.model.FhirVersion;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class RunConfigurationTest {

    @Test
    void defaultsApplyToAbsentValues() {
        RunConfiguration config = new RunConfiguration(null, null, null, null, null, null, null, null);
        assertThat(config.execution().parallelism()).isEqualTo(1);
        assertThat(config.execution().rewriteReferences()).isEqualTo(ReferenceRewriting.AUTOCREATE);
        assertThat(config.execution().timeout()).as("no limit").isNull();
        assertThat(config.execution().testScriptTimeout()).as("no limit").isNull();
        assertThat(config.execution().failFast()).isFalse();
        assertThat(config.validation().terminologyServer()).isEqualTo("n/a");
        assertThat(config.reporting().formats()).containsExactly("junit", "summary");
        assertThat(config.http().followRedirects()).isTrue();
        assertThat(config.reporting().redactHeaders())
                .containsExactly("Authorization", "Proxy-Authorization", "Cookie", "Set-Cookie");
        assertThat(config.select().selectsAll()).as("everything runs").isTrue();
    }

    @Test
    void timeoutsMustBePositive(@TempDir Path dir) throws Exception {
        Files.createDirectories(dir.resolve("Test_Scripts"));
        RunConfiguration config = new RunConfiguration(null, List.of(SuiteConfig.of(dir, "R4")), null,
                new ExecutionConfig(null, null, Duration.ZERO, Duration.ofSeconds(-1), true), null, null, null, null);

        assertThat(config.problems()).containsExactly(
                "testrunner.execution.timeout must be positive, is PT0S; leave it out for no limit",
                "testrunner.execution.test-script-timeout must be positive, is PT-1S; leave it out for no limit");
    }

    /** Each of them would only show as an error of every request, or of every validation. */
    @Test
    void timeoutsWithoutAnOffSwitchMustBePositiveToo(@TempDir Path dir) throws Exception {
        Files.createDirectories(dir.resolve("Test_Scripts"));
        ValidationConfig validation = new ValidationConfig(true, null, null, null, null, null, null, Duration.ZERO, null, null,
                new ServerModeConfig(Duration.ofSeconds(-5), null), null);
        RunConfiguration config = new RunConfiguration(null, List.of(SuiteConfig.of(dir, "R4")),
                new HttpConfig(Duration.ofSeconds(-1), Duration.ZERO, null), null, validation, null, null, null);

        assertThat(config.problems()).containsExactly(
                "testrunner.http.connect-timeout must be positive, is PT-1S; leave it out for the default",
                "testrunner.http.request-timeout must be positive, is PT0S; leave it out for the default",
                "testrunner.validation.timeout must be positive, is PT0S; leave it out for the default",
                "testrunner.validation.server.startup-timeout must be positive, is PT-5S; leave it out for the default");
    }

    @Test
    void urlsNeedHttpAndAHost(@TempDir Path dir) throws Exception {
        Files.createDirectories(dir.resolve("Test_Scripts"));
        OAuth2Config oauth2 = new OAuth2Config(URI.create("auth.example/token"), "id", "secret", null, null);
        SuiteConfig suite = SuiteConfig.of(dir, "R4").withFhirServers(Map.of(1, FhirServerConfig.of("http:/one/fhir"),
                2, FhirServerConfig.of("HTTPS://two/fhir")));
        RunConfiguration config = new RunConfiguration(new FhirServerConfig(URI.create("localhost:9101/fhir"), Map.of(), oauth2),
                List.of(suite), null, null, null, null, new PackagesConfig(null, URI.create("packages.example"),
                URI.create("ftp://ci.example")), null);

        assertThat(config.problems()).containsExactly(
                "testrunner.fhir-server.base-url 'localhost:9101/fhir' is no http(s) URL with a host",
                "testrunner.fhir-server.oauth2.token-url 'auth.example/token' is no http(s) URL with a host",
                "testrunner.suites[0].fhir-servers.1.base-url 'http:/one/fhir' is no http(s) URL with a host",
                "testrunner.packages.registry 'packages.example' is no http(s) URL with a host",
                "testrunner.packages.ci-build 'ftp://ci.example' is no http(s) URL with a host");
    }

    @Test
    void reportsEveryProblem(@TempDir Path dir) {
        RunConfiguration config = new RunConfiguration(null,
                List.of(new SuiteConfig(null, "R7", dir.resolve("missing"), null, null, null, null, null, null, null, null, null)),
                null, ExecutionConfig.parallel(0), null,
                new ReportingConfig(null, List.of("pdf"), null, null, "LOUD", null), null, null);

        assertThat(config.problems()).hasSize(4).anyMatch(p -> p.contains("does not exist"))
                .anyMatch(p -> p.contains("R7")).anyMatch(p -> p.contains("parallelism"))
                .anyMatch(p -> p.contains("LOUD"))
                .as("the validator reports its own configuration problems").noneMatch(p -> p.contains("validator-jar"));
        assertThat(config.unknownFormats(Set.of("junit", "json"))).singleElement().asString().contains("'pdf'");
    }

    /** The order of the configuration file is the order in request.http. */
    @Test
    void theHeadersOfAServerKeepTheirOrder() {
        Map<String, String> headers = new LinkedHashMap<>();
        List.of("X-Tenant", "Accept-Language", "X-Api-Key", "Authorization", "Cache-Control", "X-A", "Cookie", "B")
                .forEach(name -> headers.put(name, "v"));

        assertThat(new FhirServerConfig(null, headers, null).headers().keySet()).containsExactlyElementsOf(headers.keySet());
    }

    @Test
    void oauth2NeedsTokenUrlClientAndSecretAndNoAuthorizationHeader(@TempDir Path dir) throws Exception {
        Files.createDirectories(dir.resolve("Test_Scripts"));
        FhirServerConfig server = new FhirServerConfig(URI.create("http://s/fhir"),
                Map.of("authorization", "Bearer x"), new OAuth2Config(null, " ", null, null, null));
        RunConfiguration config = new RunConfiguration(server, List.of(SuiteConfig.of(dir, "R4")), null, null,
                ValidationConfig.disabled(), null, null, null);

        assertThat(config.problems()).containsExactly(
                "testrunner.fhir-server.oauth2.token-url is not set",
                "testrunner.fhir-server.oauth2.client-id is not set",
                "testrunner.fhir-server.oauth2.client-secret is not set",
                "testrunner.fhir-server.headers.Authorization and testrunner.fhir-server.oauth2 are both set; the"
                        + " OAuth2 access token is sent as Authorization header, so remove one of them");
    }

    @Test
    void namesTheMissingVersionModule(@TempDir Path dir) throws Exception {
        Files.createDirectories(dir.resolve("Test_Scripts"));
        RunConfiguration config = new RunConfiguration(null, List.of(SuiteConfig.of(dir, "R6")), null, null,
                ValidationConfig.disabled(), null, null, null);

        assertThat(config.problems()).isEmpty();
        assertThat(config.unsupportedVersions(Set.of(FhirVersion.R4, FhirVersion.R5)))
                .singleElement().asString().contains("testrunner-fhir-r6");
    }

    @Test
    void igsNeedAPinnedFhirVersion(@TempDir Path dir) throws Exception {
        Files.createDirectories(dir.resolve("Test_Scripts"));
        List<String> igs = List.of("hl7.at.fhir.core.r4#2.0.0");
        SuiteConfig auto = new SuiteConfig(null, null, dir, null, null, null, igs, null, null, null, null, null);
        SuiteConfig pinned = new SuiteConfig(null, "R4", dir, null, null, null, igs, null, null, null, null, null);

        assertThat(new RunConfiguration(null, List.of(auto), null, null, ValidationConfig.disabled(), null, null, null).problems())
                .singleElement().asString().contains("testrunner.suites[0].igs", "fhir-version");
        assertThat(new RunConfiguration(null, List.of(pinned), null, null, ValidationConfig.disabled(), null, null, null).problems())
                .isEmpty();
        assertThat(SuiteConfig.of(dir, null).igs()).isEmpty();
    }

    @Test
    void suiteFromAPackageNeedsNoFolderButNotBoth(@TempDir Path dir) {
        SuiteConfig fromPackage = new SuiteConfig(null, null, null, null, null, null, null, null, null, null,
                "hl7.at.fhir.core.r4#dev", null);
        SuiteConfig both = new SuiteConfig(null, null, dir, null, null, null, null, null, null, null,
                "hl7.at.fhir.core.r4#dev", null);

        assertThat(fromPackage.name()).isEqualTo("hl7.at.fhir.core.r4#dev");
        assertThat(new RunConfiguration(null, List.of(fromPackage), null, null, ValidationConfig.disabled(), null, null, null)
                .problems()).isEmpty();
        assertThat(new RunConfiguration(null, List.of(both), null, null, ValidationConfig.disabled(), null, null, null).problems())
                .singleElement().asString().contains("both base-dir and package-id");
        SuiteConfig unknownVersion = new SuiteConfig(null, "R7", null, null, null, null, null, null, null, null,
                "hl7.at.fhir.core.r4#dev", null);
        assertThat(new RunConfiguration(null, List.of(unknownVersion), null, null, ValidationConfig.disabled(), null, null, null)
                .problems()).singleElement().asString().contains("testrunner.suites[0].fhir-version", "R7");
        PackagesConfig packages = new RunConfiguration(null, null, null, null, null, null, null, null).packages();
        assertThat(packages.cacheDir()).isEqualTo(Path.of(System.getProperty("user.home"), ".fhir", "packages"));
        assertThat(packages.registry()).hasToString("https://packages.fhir.org");
        assertThat(packages.ciBuild()).hasToString("https://build.fhir.org");
    }

    @Test
    void serversOfTheDestinationsNeedAnIndexFromOneAndABaseUrl(@TempDir Path dir) throws Exception {
        Files.createDirectories(dir.resolve("Test_Scripts"));
        SuiteConfig suite = SuiteConfig.of(dir, null).withFhirServers(Map.of(
                1, FhirServerConfig.of("http://one/fhir"),
                0, FhirServerConfig.of("http://zero/fhir"),
                2, FhirServerConfig.of(null)));

        assertThat(new RunConfiguration(null, List.of(suite), null, null, ValidationConfig.disabled(), null, null, null)
                .problems()).containsExactly(
                "testrunner.suites[0].fhir-servers.0: a TestScript.destination index starts at 1",
                "testrunner.suites[0].fhir-servers.2.base-url is not set");
        assertThat(suite.fhirServers().keySet()).as("in index order").containsExactly(0, 1, 2);
    }

    @Test
    void suiteFallsBackToTheServerOfTheRun(@TempDir Path dir) {
        SuiteConfig own = new SuiteConfig("own", null, dir, null, null, null, null, null,
                FhirServerConfig.of("http://own/fhir/"), null, null, null);
        SuiteConfig shared = SuiteConfig.of(dir, null);
        RunConfiguration config = new RunConfiguration(FhirServerConfig.of("http://shared/fhir"), List.of(own, shared),
                null, null, null, null, null, null);

        assertThat(config.fhirServerOf(own).base()).contains("http://own/fhir");
        assertThat(config.fhirServerOf(shared).base()).contains("http://shared/fhir");
        assertThat(shared.name()).isEqualTo(dir.getFileName().toString());
        assertThat(shared.pinnedFhirVersion()).isEmpty();
    }
}
