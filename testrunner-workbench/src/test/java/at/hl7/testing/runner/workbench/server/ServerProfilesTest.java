package at.hl7.testing.runner.workbench.server;

import at.hl7.testing.runner.testsupport.InMemoryFhirServer;
import at.hl7.testing.runner.testsupport.InMemoryFhirServer.Answer;
import at.hl7.testing.runner.workbench.WorkbenchFixture;
import at.hl7.testing.runner.workbench.common.WorkbenchException;
import at.hl7.testing.runner.workbench.workspace.IgEntry;
import at.hl7.testing.runner.workbench.workspace.IgSource;
import at.hl7.testing.runner.workbench.workspace.OAuth2Profile;
import at.hl7.testing.runner.workbench.workspace.ServerProfile;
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

/** Server profiles: references instead of secrets, and <em>Check</em> against the server's CapabilityStatement. */
class ServerProfilesTest {

    @TempDir
    Path workspace;
    @TempDir
    Path cache;
    WorkbenchFixture fixture;
    InMemoryFhirServer server;
    ServerProfiles servers;

    @BeforeEach
    void start() {
        fixture = new WorkbenchFixture(workspace, cache);
        server = InMemoryFhirServer.start("4.0.1");
        servers = fixture.workbench.servers();
    }

    @AfterEach
    void stop() {
        server.close();
        fixture.close();
    }

    ServerProfile local(String id) {
        return new ServerProfile(id, "Local " + id, server.baseUrl(), Map.of(), null, null, null, null);
    }

    static String statement(String fhirVersion, String profilesOfPatient) {
        return """
                {"resourceType":"CapabilityStatement","status":"active","fhirVersion":"%s","kind":"instance",
                 "software":{"name":"Test Server","version":"3.1"},
                 "implementationGuide":["http://example.org/ig/example"],
                 "rest":[{"mode":"server","resource":[
                   {"type":"Patient","profile":"%s","supportedProfile":["http://elsewhere.example.org/sd/p"]},
                   {"type":"Observation"}]}]}""".formatted(fhirVersion, profilesOfPatient);
    }

    // ---- profiles

    @Test
    void aProfileIsStoredInTheWorkspaceFileAndGetsAnIdFromItsName() throws IOException {
        ServerProfile created = servers.create(new ServerProfile(null, "My Local HAPI", server.baseUrl(), Map.of(),
                null, "r4", "for the demo", null));

        assertThat(created.id()).isEqualTo("my-local-hapi");
        assertThat(created.fhirVersion()).isEqualTo("R4");
        assertThat(servers.get("my-local-hapi")).isEqualTo(created);
        assertThat(Files.readString(fixture.workbench.workspace().file())).contains("servers:", "id: my-local-hapi",
                "baseUrl: " + server.baseUrl(), "note: for the demo");
    }

    @Test
    void aHeaderThatCarriesCredentialsMustBeAReferenceNeverTheCredential() throws IOException {
        assertThatThrownBy(() -> servers.create(new ServerProfile("s", "S", server.baseUrl(),
                Map.of("Authorization", "Bearer abc123"), null, null, null, null)))
                .isInstanceOfSatisfying(WorkbenchException.class, e -> {
                    assertThat(e.getMessage()).contains("reference to an environment variable");
                    assertThat(e.getMessage()).as("the value is never repeated").doesNotContain("abc123");
                });

        ServerProfile created = servers.create(new ServerProfile("s", "S", server.baseUrl(),
                Map.of("Authorization", "Bearer ${FHIR_TOKEN}", "Accept-Language", "de"), null, null, null, null));

        assertThat(created.headers()).containsEntry("Authorization", "Bearer ${FHIR_TOKEN}");
        assertThat(Files.readString(fixture.workbench.workspace().file())).contains("Bearer ${FHIR_TOKEN}");
    }

    @Test
    void theOAuth2SecretIsAReferenceAndNotAlongsideAnAuthorizationHeader() {
        OAuth2Profile plain = new OAuth2Profile("https://auth.example.org/token", "client", "plain-secret", null, null);
        OAuth2Profile reference = new OAuth2Profile("https://auth.example.org/token", "client", "${CLIENT_SECRET}",
                "system/*.rs", "post");

        assertThatThrownBy(() -> servers.create(new ServerProfile("s", "S", server.baseUrl(), Map.of(), plain, null,
                null, null))).hasMessageContaining("client secret is a reference")
                .message().doesNotContain("plain-secret");
        assertThatThrownBy(() -> servers.create(new ServerProfile("s", "S", server.baseUrl(),
                Map.of("Authorization", "${T}"), reference, null, null, null)))
                .hasMessageContaining("Authorization header and OAuth2 are both set");

        ServerProfile created = servers.create(new ServerProfile("s", "S", server.baseUrl(), Map.of(), reference, null,
                null, null));
        assertThat(created.oauth2().clientAuthentication()).isEqualTo("POST");
        assertThat(created.oauth2().scope()).isEqualTo("system/*.rs");
    }

    @Test
    void theBaseUrlIsAnHttpUrlWithAHostAndNothingElse() {
        for (String url : new String[]{"", "ftp://host/fhir", "http:///fhir", "http://user:pw@host/fhir",
                "http://host/fhir?x=1", "http://host/fhir#top", "not a url"}) {
            assertThatThrownBy(() -> servers.create(new ServerProfile("s", "S", url, Map.of(), null, null, null,
                    null))).as(url).isInstanceOf(WorkbenchException.class);
        }
    }

    @Test
    void anIdThatExistsIsAConflictAndOneThatChangesIsRefused() {
        servers.create(local("one"));

        assertThatThrownBy(() -> servers.create(local("one"))).isInstanceOfSatisfying(WorkbenchException.class,
                e -> assertThat(e.kind()).isEqualTo(WorkbenchException.Kind.CONFLICT));
        assertThatThrownBy(() -> servers.update("one", local("two"))).hasMessageContaining("cannot change");
        assertThat(servers.update("one", new ServerProfile("one", "Renamed", server.baseUrl(), Map.of(), null, "R5",
                null, null)).name()).isEqualTo("Renamed");
    }

    @Test
    void aServerThatASuiteUsesCannotBeDeleted() {
        servers.create(local("one"));
        fixture.workbench.suites().create(new Suite("s", "suites/s", null, List.of(), "one", null));

        assertThatThrownBy(() -> servers.delete("one")).isInstanceOfSatisfying(WorkbenchException.class,
                e -> assertThat(e.getMessage()).contains("used by the suite s"));

        fixture.workbench.suites().delete("s");
        servers.delete("one");
        assertThat(servers.list()).isEmpty();
    }

    // ---- check

    @Test
    void checkReadsTheCapabilityStatementAndRemembersTheVersionAndTheResult() {
        servers.create(local("one"));

        ServerCheck check = servers.check("one");

        assertThat(check.status()).isEqualTo(200);
        assertThat(check.fhirVersion()).isEqualTo("R4");
        assertThat(check.resourceTypes()).containsExactly("Patient", "Organization");
        assertThat(check.problems()).isEmpty();
        assertThat(check.exchangeId()).isEqualTo("REQ-0001");
        assertThat(check.checkedAt()).isEqualTo("2026-12-23T10:00:00Z");
        assertThat(server.requestLines()).containsExactly("GET /metadata");
        assertThat(server.requests().getFirst().header("Accept")).isEqualTo("application/fhir+json");
        ServerProfile stored = servers.get("one");
        assertThat(stored.fhirVersion()).as("found by Check when it was not set").isEqualTo("R4");
        assertThat(stored.lastCheck().reachable()).isTrue();
        assertThat(stored.lastCheck().message()).contains("R4").contains("2 resource types");
    }

    @Test
    void checkWarnsWhenTheProfileSaysAnotherVersionThanTheServerAndNeverChangesIt() {
        servers.create(new ServerProfile("one", "One", server.baseUrl(), Map.of(), null, "R5", null, null));

        ServerCheck check = servers.check("one");

        assertThat(check.warnings()).contains("The profile says FHIR R5, the server reports R4");
        assertThat(servers.get("one").fhirVersion()).isEqualTo("R5");
    }

    @Test
    void checkShowsSoftwareDeclaredProfilesAndGuidesAndSetsThemAgainstTheIgsOfTheSuitesThatUseTheServer() {
        server.on("GET", "/metadata", Answer.json(200, statement("4.0.1", WorkbenchFixture.EXAMPLE_PATIENT)));
        servers.create(local("one"));
        fixture.workbench.igs().create(new IgEntry("example", "Example", IgSource.ofPackage("example.ig#1.0.0"), null,
                null));
        fixture.workbench.igs().create(new IgEntry("other", "Other", IgSource.ofPackage("other.ig#1.0.0"), null, null));
        fixture.workbench.suites().create(new Suite("s", "suites/s", "R4", List.of("example", "other"), "one", null));
        fixture.workbench.suites().create(new Suite("unrelated", "suites/u", "R4", List.of("other"), null, null));

        ServerCheck check = servers.check("one");

        assertThat(check.software()).isEqualTo("Test Server 3.1");
        assertThat(check.implementationGuides()).containsExactly("http://example.org/ig/example");
        assertThat(check.declaredProfiles()).containsExactlyInAnyOrder(WorkbenchFixture.EXAMPLE_PATIENT,
                "http://elsewhere.example.org/sd/p");
        assertThat(check.suites()).singleElement().satisfies(comparison -> {
            assertThat(comparison.suite()).isEqualTo("s");
            assertThat(comparison.declaredNoIg()).as("declared, no IG defines it")
                    .containsExactly("http://elsewhere.example.org/sd/p");
            assertThat(comparison.igNotDeclared()).as("an IG defines it, not declared – profiles of resources only")
                    .containsExactly(WorkbenchFixture.OTHER_OBSERVATION);
            assertThat(comparison.problems()).isEmpty();
        });
    }

    @Test
    void checkWarnsAboutASuiteForAnotherVersionThanTheServerAndAnIgThatCannotBeCompared() {
        servers.create(local("one"));
        fixture.workbench.igs().create(new IgEntry("ghost", "Ghost", IgSource.ofPackage("ghost.ig#9.9.9"), null, null));
        fixture.workbench.suites().create(new Suite("s", "suites/s", "R5", List.of("ghost"), "one", null));

        ServerCheck check = servers.check("one");

        assertThat(check.warnings()).contains("The suite s is FHIR R5, the server speaks R4");
        assertThat(check.suites().getFirst().problems()).singleElement().asString()
                .contains("ghost cannot be resolved");
    }

    @Test
    void aServerThatAnswersWithAnErrorIsAProblemOfTheCheckNotAnException() {
        server.on("GET", "/metadata", Answer.json(404, "{\"resourceType\":\"OperationOutcome\"}"));
        servers.create(local("one"));

        ServerCheck check = servers.check("one");

        assertThat(check.status()).isEqualTo(404);
        assertThat(check.problems()).singleElement().asString().contains("answered 404");
        assertThat(servers.get("one").lastCheck().message()).contains("answered 404");
        assertThat(servers.get("one").fhirVersion()).isNull();
    }

    @Test
    void anAnswerThatIsNoCapabilityStatementIsAProblem() {
        server.on("GET", "/metadata", Answer.json(200, "{\"resourceType\":\"Bundle\"}"));
        servers.create(local("one"));

        assertThat(servers.check("one").problems()).singleElement().asString()
                .contains("a Bundle, not a CapabilityStatement");
    }

    @Test
    void aFhirVersionNoModuleKnowsIsReportedAsItIs() {
        server.on("GET", "/metadata", Answer.json(200, statement("4.3.0", WorkbenchFixture.EXAMPLE_PATIENT)));
        servers.create(local("one"));

        ServerCheck check = servers.check("one");

        assertThat(check.fhirVersion()).isNull();
        assertThat(check.reportedFhirVersion()).isEqualTo("4.3.0");
        assertThat(check.warnings()).anyMatch(w -> w.contains("4.3.0, which no module of this workbench knows"));
    }

    @Test
    void aServerThatGivesNoResponseIsUnreachableAndTheCheckIsRemembered() {
        servers.create(new ServerProfile("gone", "Gone", "http://127.0.0.1:1/fhir", Map.of(), null, null, null, null));

        assertThatThrownBy(() -> servers.check("gone")).isInstanceOfSatisfying(WorkbenchException.class, e -> {
            assertThat(e.kind()).isEqualTo(WorkbenchException.Kind.SERVER_UNREACHABLE);
            assertThat(e.requestId()).contains("REQ-0001");
        });
        assertThat(servers.get("gone").lastCheck().reachable()).isFalse();
    }
}
