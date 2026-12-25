package at.hl7.testing.runner.workbench.web;

import at.hl7.testing.runner.testsupport.InMemoryFhirServer;
import at.hl7.testing.runner.testsupport.InMemoryFhirServer.Answer;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;

import java.io.IOException;

import static org.assertj.core.api.Assertions.assertThat;

/** The P1 API (ADR-0030) end to end on real HTTP: servers, IG entries bound to suites, exploring a server. */
class ApiTest extends ApiTestBase {

    // ---- workbench

    @Test
    void theWorkbenchSaysWhichVersionsItHasAModuleForAndWhichHeadersAreSecret() throws IOException {
        JsonNode info = get("/api/v1/workbench").json();

        assertThat(info.get("apiVersion").asText()).isEqualTo("v1");
        assertThat(info.get("fhirVersions")).extracting(JsonNode::asText).containsExactly("R4", "R5");
        assertThat(info.get("redactHeaders")).extracting(JsonNode::asText).contains("Authorization", "Cookie");
        assertThat(info.get("workspace").asText()).isEqualTo(WORKSPACE.toRealPath().toString());
    }

    // ---- servers

    @Test
    void aServerProfileIsCreatedWithItsLocationReadChangedAndDeleted() {
        String id = unique("srv");

        Response created = post("/api/v1/servers", "{\"id\":\"" + id
                + "\",\"name\":\"Local\",\"baseUrl\":\"http://localhost:8080/fhir\",\"headers\":{}}");
        assertThat(created.status()).isEqualTo(201);
        assertThat(created.header("Location")).isEqualTo("/api/v1/servers/" + id);
        assertThat(created.json().get("note")).as("optional values are absent, not null").isNull();
        assertThat(created.json().has("oauth2")).isFalse();

        assertThat(get("/api/v1/servers/" + id).json().get("name").asText()).isEqualTo("Local");
        assertThat(get("/api/v1/servers").json()).anyMatch(s -> s.get("id").asText().equals(id));

        Response changed = put("/api/v1/servers/" + id, "{\"name\":\"Renamed\",\"baseUrl\":"
                + "\"http://localhost:8081/fhir\",\"headers\":{},\"fhirVersion\":\"r5\"}");
        assertThat(changed.status()).isEqualTo(200);
        assertThat(changed.json().get("fhirVersion").asText()).isEqualTo("R5");

        assertThat(delete("/api/v1/servers/" + id).status()).isEqualTo(204);
        assertThat(get("/api/v1/servers/" + id).status()).isEqualTo(404);
    }

    @Test
    void aProfileWithoutAnIdGetsOneFromItsName() {
        Response created = post("/api/v1/servers", "{\"id\":\"\",\"name\":\"Hapi " + unique("x")
                + "\",\"baseUrl\":\"http://localhost:8080/fhir\",\"headers\":{}}");

        assertThat(created.status()).isEqualTo(201);
        assertThat(created.json().get("id").asText()).startsWith("hapi-x-");
    }

    @Test
    void problemsAreProblemDetailsWithAStableTypeAndWhatIsWrong() {
        String id = unique("srv");
        post("/api/v1/servers", "{\"id\":\"" + id + "\",\"name\":\"S\",\"baseUrl\":\"http://localhost:1/fhir\","
                + "\"headers\":{}}");

        Response duplicate = post("/api/v1/servers", "{\"id\":\"" + id + "\",\"name\":\"S\",\"baseUrl\":"
                + "\"http://localhost:1/fhir\",\"headers\":{}}");
        Response invalid = post("/api/v1/servers", "{\"id\":\"bad id\",\"name\":\"\",\"baseUrl\":\"ftp://x\","
                + "\"headers\":{}}");
        Response missing = get("/api/v1/servers/does-not-exist");

        assertThat(duplicate.status()).isEqualTo(409);
        assertThat(duplicate.json().get("type").asText()).isEqualTo("urn:testrunner:problem:conflict");
        assertThat(invalid.status()).isEqualTo(400);
        assertThat(invalid.header("Content-Type")).startsWith("application/problem+json");
        assertThat(invalid.json().get("type").asText()).isEqualTo("urn:testrunner:problem:validation");
        assertThat(invalid.json().get("problems")).hasSizeGreaterThanOrEqualTo(3);
        assertThat(missing.status()).isEqualTo(404);
        assertThat(missing.json().get("type").asText()).isEqualTo("urn:testrunner:problem:not-found");
    }

    @Test
    void aBodyThatIsNoJsonAndAnUnknownPathAreProblemsToo() {
        Response notJson = post("/api/v1/servers", "{not json");
        Response unknown = get("/api/v1/nothing-here");
        Response wrongMethod = send("PATCH", "/api/v1/servers", "{}");

        assertThat(notJson.status()).isEqualTo(400);
        assertThat(notJson.body()).contains("urn:testrunner:problem:validation");
        assertThat(notJson.json().get("type").asText()).isEqualTo("urn:testrunner:problem:validation");
        assertThat(unknown.status()).isEqualTo(404);
        assertThat(unknown.json().get("type").asText()).isEqualTo("urn:testrunner:problem:not-found");
        assertThat(wrongMethod.status()).isEqualTo(405);
        assertThat(wrongMethod.json().get("type").asText()).isEqualTo("urn:testrunner:problem:http-405");
    }

    @Test
    void aHeaderWithCredentialsIsAReferenceNeverTheCredentialAndNeverComesBack() {
        String id = unique("srv");

        Response plain = post("/api/v1/servers", "{\"id\":\"" + id + "\",\"name\":\"S\",\"baseUrl\":"
                + "\"http://localhost:1/fhir\",\"headers\":{\"Authorization\":\"Bearer super-secret-credential\"}}");
        Response reference = post("/api/v1/servers", "{\"id\":\"" + id + "\",\"name\":\"S\",\"baseUrl\":"
                + "\"http://localhost:1/fhir\",\"headers\":{\"Authorization\":\"Bearer ${FHIR_TOKEN}\"}}");

        assertThat(plain.status()).isEqualTo(400);
        assertThat(plain.body()).doesNotContain("super-secret-credential");
        assertThat(reference.status()).isEqualTo(201);
        assertThat(reference.json().get("headers").get("Authorization").asText()).isEqualTo("Bearer ${FHIR_TOKEN}");
    }

    @Test
    @SuppressWarnings("try")
    void checkReadsTheCapabilityStatementAndReportsAServerThatDoesNotAnswerAsBadGateway() {
        String id = unique("srv");
        try (InMemoryFhirServer server = fhirServer(id)) {
            Response check = post("/api/v1/servers/" + id + "/check", null);

            assertThat(check.status()).isEqualTo(200);
            assertThat(check.json().get("fhirVersion").asText()).isEqualTo("R4");
            assertThat(check.json().get("resourceTypes")).extracting(JsonNode::asText)
                    .containsExactly("Patient", "Organization");
            assertThat(get("/api/v1/servers/" + id).json().get("lastCheck").get("reachable").asBoolean()).isTrue();
        }
        String gone = unique("gone");
        post("/api/v1/servers", "{\"id\":\"" + gone + "\",\"name\":\"Gone\",\"baseUrl\":\"http://127.0.0.1:1/fhir\","
                + "\"headers\":{}}");

        Response unreachable = post("/api/v1/servers/" + gone + "/check", null);

        assertThat(unreachable.status()).isEqualTo(502);
        assertThat(unreachable.json().get("type").asText()).isEqualTo("urn:testrunner:problem:server-unreachable");
        assertThat(unreachable.json().get("requestId").asText()).startsWith("REQ-");
    }

    // ---- IGs and suites

    @Test
    void anIgIsAddedCheckedAsARunWouldResolveItAndItsProfilesAreListed() {
        String id = unique("ig");

        Response created = post("/api/v1/igs", "{\"id\":\"" + id + "\",\"name\":\"Example\",\"source\":"
                + "{\"package\":\"example.ig#1.0.0\"}}");
        Response check = post("/api/v1/igs/" + id + "/check", null);
        Response profiles = get("/api/v1/igs/" + id + "/profiles");

        assertThat(created.status()).isEqualTo(201);
        assertThat(created.json().get("source").get("package").asText()).isEqualTo("example.ig#1.0.0");
        assertThat(created.json().get("source").has("path")).isFalse();
        assertThat(check.status()).isEqualTo(200);
        assertThat(check.json().get("resolved").asBoolean()).isTrue();
        assertThat(check.json().get("version").asText()).isEqualTo("1.0.0");
        assertThat(check.json().get("checksum").asText()).isIn("verified", "not-checked");
        assertThat(check.json().get("profileCount").asInt()).isEqualTo(1);
        assertThat(profiles.json()).singleElement().satisfies(profile -> {
            assertThat(profile.get("url").asText()).isEqualTo("http://example.org/fhir/StructureDefinition/example-patient");
            assertThat(profile.get("type").asText()).isEqualTo("Patient");
        });
    }

    @Test
    void anIgThatCannotBeResolvedIsAProblemOfTheCheckNotOfTheRequest() {
        String id = unique("ig");
        post("/api/v1/igs", "{\"id\":\"" + id + "\",\"name\":\"Ghost\",\"source\":{\"package\":\"ghost.ig#9.9.9\"}}");

        Response check = post("/api/v1/igs/" + id + "/check", null);

        assertThat(check.status()).isEqualTo(200);
        assertThat(check.json().get("resolved").asBoolean()).isFalse();
        assertThat(check.json().get("problems")).isNotEmpty();
    }

    @Test
    void aUrlAndAPathOutsideTheWorkspaceAreNotAcceptableAsIgSources() {
        Response url = post("/api/v1/igs", "{\"id\":\"" + unique("ig") + "\",\"name\":\"U\",\"source\":{\"package\":"
                + "\"https://example.org/ig.tgz\"}}");
        Response outside = post("/api/v1/igs", "{\"id\":\"" + unique("ig") + "\",\"name\":\"O\",\"source\":{\"path\":"
                + "\"../../etc\"}}");

        assertThat(url.status()).isEqualTo(400);
        assertThat(url.json().get("problems").toString()).contains("a URL is not accepted");
        assertThat(outside.status()).isEqualTo(400);
        assertThat(outside.json().get("problems").toString()).contains("below the workspace");
    }

    @Test
    void aSuiteIsBoundToIgsAndTheyAreResolvedAsARunWould() {
        String ig = unique("ig");
        String suite = unique("suite");
        post("/api/v1/igs", "{\"id\":\"" + ig + "\",\"name\":\"Example\",\"source\":{\"package\":\"example.ig#1.0.0\"}}");
        Response created = post("/api/v1/suites", "{\"name\":\"" + suite + "\",\"path\":\"suites/" + suite
                + "\",\"fhirVersion\":\"R4\",\"igs\":[]}");

        Response bound = put("/api/v1/suites/" + suite + "/igs", "{\"igs\":[\"" + ig + "\"]}");
        Response resolved = get("/api/v1/suites/" + suite + "/igs");

        assertThat(created.status()).isEqualTo(201);
        assertThat(created.header("Location")).isEqualTo("/api/v1/suites/" + suite);
        assertThat(created.json().get("exists").asBoolean()).isFalse();
        assertThat(bound.status()).isEqualTo(200);
        assertThat(resolved.json().get("problems")).isEmpty();
        assertThat(resolved.json().get("igs")).singleElement().satisfies(bound1 -> {
            assertThat(bound1.get("id").asText()).isEqualTo(ig);
            assertThat(bound1.get("check").get("resolved").asBoolean()).isTrue();
            assertThat(bound1.get("entry").get("name").asText()).isEqualTo("Example");
        });
        assertThat(resolved.json().get("validatorCost").asText()).contains("FHIR R4").contains("1 IG");
        assertThat(delete("/api/v1/igs/" + ig).status()).as("an IG a suite uses").isEqualTo(409);
        assertThat(put("/api/v1/suites/" + suite + "/igs", "{\"igs\":[\"nope\"]}").status()).isEqualTo(400);
    }

    // ---- explore

    @Test
    void aRequestIsSentToAConfiguredServerAndTheExchangeComesBackAndCanBeFetchedAgain() {
        String id = unique("srv");
        try (InMemoryFhirServer server = fhirServer(id)) {
            server.on("GET", "/Patient/1", Answer.json(200, PATIENT));

            Response sent = post("/api/v1/explore/requests", "{\"serverId\":\"" + id
                    + "\",\"method\":\"GET\",\"path\":\"Patient/1\"}");
            String exchange = sent.json().get("id").asText();

            assertThat(sent.status()).isEqualTo(200);
            assertThat(exchange).startsWith("REQ-");
            assertThat(sent.json().get("response").get("status").asInt()).isEqualTo(200);
            assertThat(sent.json().get("response").get("body").get("content").asText()).contains("Muster");
            assertThat(get("/api/v1/explore/exchanges/" + exchange).json()).isEqualTo(sent.json());
            JsonNode raw = get("/api/v1/explore/exchanges/" + exchange + "/raw").json();
            assertThat(raw.get("request").asText()).startsWith("GET " + server.baseUrl() + "/Patient/1 HTTP/1.1");
            assertThat(raw.get("response").asText()).contains("Muster");
        }
    }

    @Test
    @SuppressWarnings("try")
    void aRequestOutsideTheServerIsRefusedAndAServerThatDoesNotAnswerIsABadGatewayWithTheRequestId() {
        String id = unique("srv");
        try (InMemoryFhirServer ignored = fhirServer(id)) {
            Response outside = post("/api/v1/explore/requests", "{\"serverId\":\"" + id
                    + "\",\"method\":\"GET\",\"path\":\"http://evil.example.org/x\"}");

            assertThat(outside.status()).isEqualTo(400);
            assertThat(outside.json().get("type").asText()).isEqualTo("urn:testrunner:problem:request-outside-server");
        }
        String gone = unique("gone");
        post("/api/v1/servers", "{\"id\":\"" + gone + "\",\"name\":\"Gone\",\"baseUrl\":\"http://127.0.0.1:1/fhir\","
                + "\"headers\":{}}");

        Response unreachable = post("/api/v1/explore/requests", "{\"serverId\":\"" + gone
                + "\",\"method\":\"GET\",\"path\":\"Patient\"}");

        assertThat(unreachable.status()).isEqualTo(502);
        String requestId = unreachable.json().get("requestId").asText();
        assertThat(get("/api/v1/explore/exchanges/" + requestId + "/raw").json().get("error").asText())
                .contains("No response received");
    }

    @Test
    void aCredentialThatIsSentIsNeverInWhatTheApiReturns() {
        String id = unique("srv");
        String secret = System.getenv("PATH");
        try (InMemoryFhirServer server = InMemoryFhirServer.start("4.0.1")) {
            server.on("GET", "/Patient/1", Answer.json(200, PATIENT));
            post("/api/v1/servers", "{\"id\":\"" + id + "\",\"name\":\"S\",\"baseUrl\":\"" + server.baseUrl()
                    + "\",\"headers\":{\"Authorization\":\"Bearer ${PATH}\"}}");

            Response sent = post("/api/v1/explore/requests", "{\"serverId\":\"" + id
                    + "\",\"method\":\"GET\",\"path\":\"Patient/1\"}");
            String exchange = sent.json().get("id").asText();

            assertThat(server.requests().getFirst().header("Authorization")).isEqualTo("Bearer " + secret);
            assertThat(sent.body()).doesNotContain(secret).contains("Bearer ***");
            assertThat(get("/api/v1/explore/exchanges/" + exchange + "/raw").body()).doesNotContain(secret);
            assertThat(get("/api/v1/servers/" + id).body()).doesNotContain(secret);
        }
    }

    @Test
    void anExpressionIsEvaluatedOnTheResponseWithItsNotesAndAnAssertionIsPreviewed() {
        String id = unique("srv");
        try (InMemoryFhirServer server = fhirServer(id)) {
            server.on("GET", "/Patient/1", Answer.json(200, PATIENT));
            String exchange = post("/api/v1/explore/requests", "{\"serverId\":\"" + id
                    + "\",\"method\":\"GET\",\"path\":\"Patient/1\"}").json().get("id").asText();

            JsonNode names = post("/api/v1/explore/evaluations", "{\"exchangeId\":\"" + exchange
                    + "\",\"kind\":\"fhirpath\",\"expression\":\"Patient.name.given\"}").json();
            JsonNode rejected = post("/api/v1/explore/evaluations", "{\"exchangeId\":\"" + exchange
                    + "\",\"kind\":\"fhirpath\",\"expression\":\"Patient.deceased.ofType(boolean)\"}").json();
            JsonNode path = post("/api/v1/explore/evaluations", "{\"exchangeId\":\"" + exchange
                    + "\",\"kind\":\"jsonpath\",\"expression\":\"$.name[0].family\"}").json();
            JsonNode verdict = post("/api/v1/explore/assertion-previews", "{\"exchangeId\":\"" + exchange
                    + "\",\"assertion\":{\"responseCode\":\"404\",\"warningOnly\":false}}").json();
            JsonNode passes = post("/api/v1/explore/assertion-previews", "{\"exchangeId\":\"" + exchange
                    + "\",\"assertion\":{\"response\":\"okay\",\"warningOnly\":false},\"version\":\"R5\"}").json();

            assertThat(names.get("values")).extracting(v -> v.get("text").asText()).containsExactly("Andreas", "Max");
            assertThat(names.get("notes")).extracting(n -> n.get("id").asText()).containsExactly("several-values");
            assertThat(rejected.get("error").asText()).containsIgnoringCase("ofType");
            assertThat(rejected.get("notes")).extracting(n -> n.get("id").asText()).containsExactly("fhirpath-oftype");
            assertThat(path.get("values")).extracting(v -> v.get("text").asText()).containsExactly("Muster");
            assertThat(verdict.get("outcome").asText()).isEqualTo("fail");
            assertThat(verdict.get("message").asText()).contains("404").contains("200");
            assertThat(verdict.get("version").asText()).isEqualTo("R4");
            assertThat(passes.get("outcome").asText()).isEqualTo("pass");
            assertThat(passes.get("version").asText()).isEqualTo("R5");
        }
    }

    @Test
    void anAssertionThatIsNotValidInTheVersionIsAProblemWithTheReason() {
        String id = unique("srv");
        try (InMemoryFhirServer server = fhirServer(id)) {
            server.on("GET", "/Patient/1", Answer.json(200, PATIENT));
            String exchange = post("/api/v1/explore/requests", "{\"serverId\":\"" + id
                    + "\",\"method\":\"GET\",\"path\":\"Patient/1\"}").json().get("id").asText();

            Response invalid = post("/api/v1/explore/assertion-previews", "{\"exchangeId\":\"" + exchange
                    + "\",\"assertion\":{\"response\":\"nonsense\"}}");
            Response unknown = post("/api/v1/explore/evaluations",
                    "{\"exchangeId\":\"REQ-9999\",\"kind\":\"fhirpath\",\"expression\":\"x\"}");

            assertThat(invalid.status()).isEqualTo(400);
            assertThat(invalid.json().get("detail").asText()).contains("not valid in FHIR R4");
            assertThat(unknown.status()).isEqualTo(404);
        }
    }
}
