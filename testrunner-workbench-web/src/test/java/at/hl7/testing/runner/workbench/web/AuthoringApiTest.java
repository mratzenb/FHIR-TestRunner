package at.hl7.testing.runner.workbench.web;

import at.hl7.testing.runner.testsupport.FakeValidatorServer;
import at.hl7.testing.runner.testsupport.InMemoryFhirServer;
import at.hl7.testing.runner.testsupport.InMemoryFhirServer.Answer;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The P2 API (ADR-0030, ADR-0034, ADR-0035, ADR-0037, ADR-0038) end to end on real HTTP: the TestScripts and fixtures of a suite,
 * validators, generators and generations, drafts – with the problem types and statuses the contract promises.
 */
class AuthoringApiTest extends ApiTestBase {

    static final String PATIENT_FIXTURE = "{\"resourceType\":\"Patient\",\"id\":\"pat-1\",\"name\":[{\"family\":\"Muster\"}]}";

    static String testScript(String id, String fixtureReference) {
        return "{\"resourceType\":\"TestScript\",\"id\":\"" + id + "\",\"url\":\"http://example.org/TestScript/" + id
                + "\",\"name\":\"" + id.replace("-", "") + "\",\"status\":\"draft\",\"fixture\":[{\"id\":\"patient\","
                + "\"autocreate\":false,\"autodelete\":false,\"resource\":{\"reference\":\"" + fixtureReference + "\"}}],"
                + "\"test\":[{\"id\":\"t1\",\"name\":\"create\",\"action\":[{\"operation\":{\"type\":{\"system\":"
                + "\"http://terminology.hl7.org/CodeSystem/testscript-operation-codes\",\"code\":\"create\"},"
                + "\"resource\":\"Patient\",\"sourceId\":\"patient\"}},{\"assert\":{\"direction\":\"response\","
                + "\"responseCode\":\"201\",\"warningOnly\":false}}]}]}";
    }

    static String json(String text) {
        return JSON.valueToTree(text).toString();
    }

    String suite() {
        String name = unique("suite");
        Response created = post("/api/v1/suites", "{\"name\":\"" + name + "\",\"path\":\"" + name
                + "\",\"fhirVersion\":\"R4\",\"igs\":[]}");
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        return name;
    }

    // ---- TestScripts

    @Test
    void theStructureOfATestScriptIsDescribedEditedByThePathOfAnElementAndTheEditedTextPassesTheCheck() {
        String suite = suite();
        String base = "/api/v1/suites/" + suite;
        assertThat(post(base + "/fixtures", "{\"name\":\"Patient-pat-1.json\",\"text\":" + json(PATIENT_FIXTURE)
                + ",\"replace\":false}").status()).isEqualTo(201);
        String text = testScript("structured", "Patient/pat-1");

        Response described = post(base + "/testscripts/structure", "{\"text\":" + json(text) + ",\"edits\":[]}");

        assertThat(described.status()).as(described.body()).isEqualTo(200);
        assertThat(described.json().get("editable").asBoolean()).isTrue();
        assertThat(described.json().get("version").asText()).isEqualTo("R4");
        assertThat(described.json().get("sections")).extracting(n -> n.get("path").asText()).containsExactly("setup", "test[0]",
                "teardown");
        assertThat(described.json().get("sections").get(1).get("actions").get(1).get("fields").get(0).get("name").asText())
                .isEqualTo("responseCode");

        Response edited = post(base + "/testscripts/structure", "{\"text\":" + json(text) + ",\"edits\":["
                + "{\"op\":\"set\",\"path\":\"test[0].action[1]\",\"name\":\"responseCode\",\"value\":\"200\"},"
                + "{\"op\":\"add-action\",\"path\":\"test[0]\",\"kind\":\"assert\",\"fields\":{\"resource\":\"Patient\"}}]}");

        assertThat(edited.status()).as(edited.body()).isEqualTo(200);
        assertThat(edited.json().get("text").asText()).contains("\"responseCode\": \"200\"").contains("\"resource\": \"Patient\"");
        assertThat(edited.json().get("sections").get(1).get("actions")).hasSize(3);
        Response checked = post(base + "/testscripts/check", "{\"text\":" + json(edited.json().get("text").asText()) + "}");
        assertThat(checked.json().get("state").asText()).as(checked.body()).isEqualTo("ok");
        assertThat(get(base + "/testscripts").json()).as("nothing was written to the suite").isEmpty();

        Response refused = post(base + "/testscripts/structure", "{\"text\":" + json(text) + ",\"edits\":["
                + "{\"op\":\"set\",\"path\":\"test[0].action[1]\",\"name\":\"responseCode\",\"value\":\"200\"},"
                + "{\"op\":\"set\",\"path\":\"test[4]\",\"name\":\"name\",\"value\":\"x\"}]}");
        assertThat(refused.status()).isEqualTo(400);
        assertThat(refused.json().get("type").asText()).isEqualTo("urn:testrunner:problem:validation");
        assertThat(refused.json().get("problems").get(0).asText()).contains("Edit 2 (set)").contains("there is no test[4]");

        Response xml = post(base + "/testscripts/structure", "{\"text\":\"<TestScript xmlns=\\\"http://hl7.org/fhir\\\"/>\","
                + "\"edits\":[]}");
        assertThat(xml.json().get("editable").asBoolean()).isFalse();
        assertThat(xml.json().get("reason").asText()).contains("edited as text");
        assertThat(post("/api/v1/suites/nope/testscripts/structure", "{\"text\":\"{}\",\"edits\":[]}").status()).isEqualTo(404);
    }

    @Test
    void whatAnOperationAndAnAssertionCanHoldIsAskedForPerFhirVersion() {
        Response r4 = get("/api/v1/testscript-schemas/R4");
        Response r5 = get("/api/v1/testscript-schemas/r5");

        assertThat(r4.status()).isEqualTo(200);
        assertThat(r4.json().get("version").asText()).isEqualTo("R4");
        assertThat(r4.json().get("checks")).hasSize(12);
        assertThat(r4.json().get("checks")).anyMatch(c -> c.get("name").asText().equals("requestMethod") && !c.get("supported").asBoolean());
        assertThat(r4.json().get("assertion")).extracting(n -> n.get("name").asText()).doesNotContain("stopTestOnFail");
        assertThat(r5.json().get("assertion")).extracting(n -> n.get("name").asText()).contains("stopTestOnFail");
        assertThat(get("/api/v1/testscript-schemas/R9").status()).isEqualTo(400);
    }

    @Test
    void aTestScriptIsAddedCheckedReadEditedAndDeletedThroughTheApi() {
        String suite = suite();
        String base = "/api/v1/suites/" + suite;
        assertThat(post(base + "/fixtures", "{\"name\":\"Patient-pat-1.json\",\"text\":" + json(PATIENT_FIXTURE)
                + ",\"replace\":false}").status()).isEqualTo(201);

        Response added = post(base + "/testscripts", "{\"name\":\"TestScript-one.json\",\"text\":"
                + json(testScript("one", "Patient/pat-1")) + ",\"replace\":false}");

        assertThat(added.status()).as(added.body()).isEqualTo(201);
        assertThat(added.header("Location")).isEqualTo(base + "/testscripts/TestScript-one.json");
        assertThat(added.json().get("check").get("state").asText()).isEqualTo("ok");
        assertThat(added.json().get("validation").get("state").asText()).as("no validator is configured")
                .isEqualTo("not-validated");
        assertThat(added.json().get("check").has("file")).isTrue();

        JsonNode list = get(base + "/testscripts").json();
        assertThat(list).singleElement().satisfies(e -> {
            assertThat(e.get("file").asText()).isEqualTo("TestScript-one.json");
            assertThat(e.get("state").asText()).isEqualTo("ok");
            assertThat(e.get("tests").asInt()).isEqualTo(1);
        });

        Response file = get(base + "/testscripts/TestScript-one.json");
        assertThat(file.status()).isEqualTo(200);
        assertThat(file.json().get("text").asText()).isEqualTo(testScript("one", "Patient/pat-1"));
        assertThat(file.json().get("writable").asBoolean()).isTrue();

        Response checked = post(base + "/testscripts/check", "{\"text\":" + json(testScript("two", "Patient/nobody")) + "}");
        assertThat(checked.json().get("state").asText()).isEqualTo("problems");
        assertThat(checked.json().get("problems").get(0).asText()).startsWith("No Example Instance found");
        assertThat(checked.json().get("fixtures").get(0).get("origin").asText()).isEqualTo("missing");

        Response edited = put(base + "/testscripts/TestScript-one.json", "{\"text\":" + json(testScript("one",
                "Patient/pat-1").replace("\"draft\"", "\"active\"")) + ",\"replace\":false}");
        assertThat(edited.status()).isEqualTo(200);
        assertThat(get(base + "/testscripts/TestScript-one.json").json().get("text").asText()).contains("\"active\"");

        assertThat(delete(base + "/testscripts/TestScript-one.json").status()).isEqualTo(204);
        assertThat(get(base + "/testscripts/TestScript-one.json").status()).isEqualTo(404);
    }

    @Test
    void whatDoesNotPassTheGatesIsRefusedAsCheckFailedWithEveryProblemAndNothingIsWritten() {
        String suite = suite();
        String base = "/api/v1/suites/" + suite;

        Response failed = post(base + "/testscripts", "{\"name\":\"TestScript-bad.json\",\"text\":"
                + json(testScript("bad", "Patient/nobody")) + ",\"replace\":false}");

        assertThat(failed.status()).isEqualTo(422);
        assertThat(failed.header("Content-Type")).startsWith("application/problem+json");
        assertThat(failed.json().get("type").asText()).isEqualTo("urn:testrunner:problem:check-failed");
        assertThat(failed.json().get("problems").get(0).asText()).startsWith("Check: No Example Instance found");
        assertThat(get(base + "/testscripts").json()).isEmpty();
    }

    @Test
    void aFileThatExistsIsAConflictAndANameIsNeverAPath() {
        String suite = suite();
        String base = "/api/v1/suites/" + suite;
        String body = "{\"name\":\"TestScript-c.json\",\"text\":" + json(testScript("c", "#pat").replace("#pat",
                "#pat")) + ",\"replace\":false}";
        // a contained fixture needs no file
        String contained = testScript("c", "#pat").replace("\"fixture\":[", "\"contained\":[{\"resourceType\":\"Patient\","
                + "\"id\":\"pat\"}],\"fixture\":[");
        body = "{\"name\":\"TestScript-c.json\",\"text\":" + json(contained) + ",\"replace\":false}";

        assertThat(post(base + "/testscripts", body).status()).isEqualTo(201);
        Response again = post(base + "/testscripts", body);
        Response traversal = post(base + "/testscripts", "{\"name\":\"../TestScript-x.json\",\"text\":" + json(contained)
                + ",\"replace\":false}");

        assertThat(again.status()).isEqualTo(409);
        assertThat(again.json().get("type").asText()).isEqualTo("urn:testrunner:problem:conflict");
        assertThat(traversal.status()).isEqualTo(400);
        assertThat(traversal.json().get("type").asText()).isEqualTo("urn:testrunner:problem:validation");
        assertThat(get(base + "/testscripts/..%2F..%2Fsecret.json").status()).isIn(400, 404);
    }

    @Test
    void aSuiteOutsideTheWorkspaceIsReadableButNotWritable(@TempDir Path outside) throws IOException {
        Files.createDirectories(outside.resolve("Test_Scripts"));
        String name = unique("external");
        assertThat(post("/api/v1/suites", "{\"name\":\"" + name + "\",\"path\":\"" + outside.toString().replace("\\", "\\\\")
                + "\",\"fhirVersion\":\"R4\",\"igs\":[]}").status()).isEqualTo(201);

        Response write = post("/api/v1/suites/" + name + "/testscripts", "{\"name\":\"TestScript-x.json\",\"text\":"
                + json(testScript("x", "#pat")) + ",\"replace\":false}");

        assertThat(get("/api/v1/suites/" + name + "/testscripts").status()).isEqualTo(200);
        assertThat(get("/api/v1/suites/" + name).json().get("writable").asBoolean()).as("so a front end need not try").isFalse();
        assertThat(write.status()).as("refused before any problem of the text is asked to be fixed").isEqualTo(400);
        assertThat(write.json().get("type").asText()).isEqualTo("urn:testrunner:problem:path-outside-workspace");
        assertThat(Files.list(outside.resolve("Test_Scripts"))).isEmpty();
    }

    @Test
    void validationIsNotValidatedWithoutAValidatorAndTheReasonIsSaid() {
        String suite = suite();

        Response validated = post("/api/v1/suites/" + suite + "/testscripts/validate", "{\"text\":"
                + json(testScript("v", "#pat")) + "}");

        assertThat(validated.status()).isEqualTo(200);
        assertThat(validated.json().get("state").asText()).isEqualTo("not-validated");
        assertThat(validated.json().get("reason").asText()).contains("There is no validator for FHIR R4");
    }

    // ---- fixtures

    @Test
    void aFixtureHasItsUsersItsExpectationAndIsNotDeletedWhileUsedWithoutForce() {
        String suite = suite();
        String base = "/api/v1/suites/" + suite;
        post(base + "/fixtures", "{\"name\":\"Patient-pat-1.json\",\"text\":" + json(PATIENT_FIXTURE) + ",\"replace\":false}");
        post(base + "/testscripts", "{\"name\":\"TestScript-u.json\",\"text\":" + json(testScript("u", "Patient/pat-1"))
                + ",\"replace\":false}");

        JsonNode entry = get(base + "/fixtures").json().get(0);
        assertThat(entry.get("file").asText()).isEqualTo("Patient-pat-1.json");
        assertThat(entry.get("usedBy").get(0).get("testScript").asText()).isEqualTo("TestScript-u.json");
        assertThat(entry.get("unused").asBoolean()).isFalse();

        Response conflict = delete(base + "/fixtures/Patient-pat-1.json");
        assertThat(conflict.status()).isEqualTo(409);
        assertThat(conflict.json().get("problems").get(0).asText()).contains("TestScript-u.json");

        Response marked = put(base + "/fixtures/Patient-pat-1.json/expectation",
                "{\"expectation\":\"invalid\",\"reason\":\"A negative example\"}");
        assertThat(marked.json().get("expectation").asText()).isEqualTo("invalid");
        assertThat(get(base + "/fixtures/Patient-pat-1.json").json().get("entry").get("reason").asText())
                .isEqualTo("A negative example");

        assertThat(delete(base + "/fixtures/Patient-pat-1.json?force=true").status()).isEqualTo(204);
        assertThat(get(base + "/fixtures").json()).isEmpty();
    }

    @Test
    void aFixtureThatIsNoJsonIsCheckedAsAProblemOfTheFileAndRefusedWhenSaved() {
        String suite = suite();
        String base = "/api/v1/suites/" + suite;

        Response check = post(base + "/fixtures/check", "{\"file\":\"Patient-x.json\",\"text\":\"{ nope\"}");
        Response save = post(base + "/fixtures", "{\"name\":\"Patient-x.json\",\"text\":\"{ nope\",\"replace\":false}");

        assertThat(check.json().get("problems").get(0).asText()).startsWith("It is no valid JSON");
        assertThat(check.json().get("savable").asBoolean()).isFalse();
        assertThat(save.status()).isEqualTo(422);
        assertThat(save.json().get("type").asText()).isEqualTo("urn:testrunner:problem:check-failed");
    }

    // ---- the workspace

    @Test
    void aFileOfTheWorkspaceIsReadToBeImportedAndNothingElseIs() throws IOException {
        Files.writeString(WORKSPACE.resolve("import-me.json"), testScript("imp", "#pat"));
        Files.writeString(WORKSPACE.resolve("notes.txt"), "no");

        Response read = get("/api/v1/workspace/files?path=import-me.json");

        assertThat(read.status()).isEqualTo(200);
        assertThat(read.json().get("name").asText()).isEqualTo("import-me.json");
        assertThat(read.json().get("format").asText()).isEqualTo("json");
        assertThat(read.json().get("text").asText()).isEqualTo(testScript("imp", "#pat"));
        assertThat(get("/api/v1/workspace/files?path=..%2Fetc%2Fpasswd.json").json().get("type").asText())
                .isEqualTo("urn:testrunner:problem:path-outside-workspace");
        assertThat(get("/api/v1/workspace/files?path=notes.txt").status()).isEqualTo(400);
        assertThat(get("/api/v1/workspace/files?path=missing.json").status()).isEqualTo(404);
        assertThat(get("/api/v1/workspace/files").status()).isEqualTo(400);
    }

    // ---- validators

    @Test
    void anAttachedValidatorIsAddedCheckedAndUsedAndTheNegativeControlCatchesOneThatValidatesNothing(@TempDir Path folder) {
        try (FakeValidatorServer fake = FakeValidatorServer.start(folder, "-version", "4.0")) {
            String id = unique("val");

            Response created = post("/api/v1/validators", "{\"id\":\"" + id + "\",\"name\":\"Fake\",\"mode\":\"attach\","
                    + "\"fhirVersion\":\"R4\",\"url\":\"" + fake.url() + "\",\"igs\":[],\"allowRemote\":false}");
            assertThat(created.status()).as(created.body()).isEqualTo(201);
            assertThat(created.header("Location")).isEqualTo("/api/v1/validators/" + id);
            assertThat(get("/api/v1/validators").json()).anyMatch(v -> v.get("id").asText().equals(id));

            String suite = suite();
            Response validated = post("/api/v1/suites/" + suite + "/testscripts/validate", "{\"text\":"
                    + json(testScript("v", "#pat")) + ",\"validatorId\":\"" + id + "\"}");
            assertThat(validated.json().get("state").asText()).isEqualTo("valid");
            assertThat(validated.json().get("validator").asText()).isEqualTo(id);

            Response check = post("/api/v1/validators/" + id + "/check", "");
            assertThat(check.status()).isEqualTo(200);
            assertThat(check.json().get("ready").asBoolean()).as("the fake says valid to everything").isFalse();
            assertThat(check.json().get("problems").get(0).asText()).contains("validates nothing");

            assertThat(delete("/api/v1/validators/" + id).status()).isEqualTo(204);
            assertThat(delete("/api/v1/validators/" + id).status()).isEqualTo(404);
        }
    }

    @Test
    void aValidatorThatCannotBeAnAttachedOneIsRefusedWithTheReasons() {
        Response refused = post("/api/v1/validators", "{\"id\":\"\",\"name\":\"Far\",\"mode\":\"attach\","
                + "\"fhirVersion\":\"R4\",\"url\":\"http://validator.example.org:8082\",\"igs\":[],\"allowRemote\":false}");

        assertThat(refused.status()).isEqualTo(400);
        assertThat(refused.json().get("problems").get(0).asText()).contains("not on this machine");
    }

    // ---- generators, generations and drafts, from an exchange

    @Test
    void anExchangeBecomesATestScriptAndAFixtureThroughAGenerationAndADraftThatIsSavedToTheSuite() throws Exception {
        String suite = suite();
        String server = unique("srv");
        try (InMemoryFhirServer fhir = fhirServer(server)) {
            fhir.on("POST", "/Patient", new Answer(201, "{\"resourceType\":\"Patient\",\"id\":\"7\"}", Map.of(
                    "Content-Type", "application/fhir+json")));
            JsonNode exchange = post("/api/v1/explore/requests", "{\"serverId\":\"" + server
                    + "\",\"method\":\"POST\",\"path\":\"Patient\",\"body\":" + json(PATIENT_FIXTURE.replace("\"id\":\"pat-1\",",
                    "")) + "}").json();
            String exchangeId = exchange.get("id").asText();

            assertThat(get("/api/v1/generators").json()).anySatisfy(g -> {
                assertThat(g.get("id").asText()).isEqualTo("exchange");
                assertThat(g.get("enabled").asBoolean()).isTrue();
                assertThat(g.get("options")).extracting(o -> o.get("name").asText()).contains("assertions");
            });
            JsonNode suggestions = get("/api/v1/explore/exchanges/" + exchangeId + "/assertion-suggestions").json();
            assertThat(suggestions).anySatisfy(s -> {
                assertThat(s.get("id").asText()).isEqualTo("status");
                assertThat(s.get("defaultOn").asBoolean()).isTrue();
                assertThat(s.get("outcome").asText()).isEqualTo("pass");
            });

            Response started = post("/api/v1/generations", "{\"generator\":\"exchange\",\"suite\":\"" + suite
                    + "\",\"target\":{\"kind\":\"exchange\",\"exchangeIds\":[\"" + exchangeId + "\"]},\"options\":"
                    + "{\"assertions\":\"status\\nresource-type\"}}");
            assertThat(started.status()).as(started.body()).isEqualTo(202);
            String generation = started.json().get("id").asText();
            assertThat(started.header("Location")).isEqualTo("/api/v1/generations/" + generation);

            JsonNode ended = awaitGeneration(generation);
            assertThat(ended.get("state").asText()).as(ended.toString()).isEqualTo("finished");
            String draftId = ended.get("draftId").asText();

            JsonNode draft = get("/api/v1/drafts/" + draftId).json();
            assertThat(draft.get("artifacts")).extracting(a -> a.get("kind").asText()).containsExactly("testscript", "fixture");
            assertThat(draft.get("artifacts")).allSatisfy(a -> assertThat(a.get("savable").asBoolean()).isTrue());
            assertThat(get("/api/v1/drafts").json()).anyMatch(d -> d.get("id").asText().equals(draftId));
            assertThat(get("/api/v1/drafts?suite=" + suite).json()).anyMatch(d -> d.get("id").asText().equals(draftId));
            assertThat(get("/api/v1/drafts?suite=no-such-suite").json()).isEmpty();
            assertThat(get("/api/v1/suites/" + suite).json().get("writable").asBoolean()).isTrue();

            Response events = rawEvents(generation);
            assertThat(events.header("Content-Type")).startsWith("text/event-stream");
            assertThat(events.body()).contains("event:generation-started", "event:generation-finished", "id:1");

            Response saved = post("/api/v1/drafts/" + draftId + "/save", "{}");
            assertThat(saved.status()).as(saved.body()).isEqualTo(200);
            assertThat(saved.json().get("files")).extracting(f -> f.get("file").asText()).containsExactly(
                    "Patient-gen-post-patient-201.json", "TestScript-post-patient-201.json");
            assertThat(get("/api/v1/suites/" + suite + "/testscripts").json().get(0).get("state").asText()).isEqualTo("ok");

            assertThat(post("/api/v1/generations/" + generation + "/cancel", "").json().get("state").asText())
                    .as("an ended generation stays as it ended").isEqualTo("finished");
            assertThat(delete("/api/v1/drafts/" + draftId).status()).isEqualTo(204);
        }
    }

    @Test
    void aGenerationThatCannotStartIsAProblemWithAStableType() {
        String suite = suite();

        Response unknown = post("/api/v1/generations", "{\"generator\":\"nope\",\"suite\":\"" + suite
                + "\",\"target\":{\"kind\":\"exchange\",\"exchangeIds\":[]}}");
        Response invalid = post("/api/v1/generations", "{\"generator\":\"exchange\",\"suite\":\"" + suite
                + "\",\"target\":{\"kind\":\"resource-type\",\"reference\":\"Patient\",\"exchangeIds\":[]},"
                + "\"options\":{\"fixtureSource\":\"sometimes\"}}");

        assertThat(unknown.status()).isEqualTo(422);
        assertThat(unknown.json().get("type").asText()).isEqualTo("urn:testrunner:problem:generator-failed");
        assertThat(invalid.status()).isEqualTo(400);
        assertThat(invalid.json().get("problems")).hasSizeGreaterThanOrEqualTo(2);
        assertThat(get("/api/v1/generations/g-nope").status()).isEqualTo(404);
        assertThat(get("/api/v1/generations/g-nope/events").status()).isEqualTo(404);
    }

    @Test
    void textThatDidNotPassIsKeptAsADraftAndTheNewRoutesNeedTheAccessToken() {
        String suite = suite();

        Response kept = post("/api/v1/drafts", "{\"suite\":\"" + suite + "\",\"artifacts\":[{\"kind\":\"testscript\","
                + "\"name\":\"TestScript-fixme.json\",\"content\":" + json(testScript("fixme", "Patient/nobody")) + "}]}");

        assertThat(kept.status()).isEqualTo(201);
        assertThat(kept.json().get("generator").asText()).isEqualTo("manual");
        assertThat(kept.json().get("artifacts").get(0).get("savable").asBoolean()).isFalse();
        assertThat(kept.json().get("artifacts").get(0).get("reasons").get(0).asText()).startsWith("No Example Instance");
        for (String path : new String[]{"/api/v1/validators", "/api/v1/generators", "/api/v1/drafts",
                "/api/v1/suites/" + suite + "/fixtures", "/api/v1/workspace/files?path=x.json"}) {
            assertThat(raw("GET", path, Map.of()).status()).as(path).isEqualTo(401);
        }
    }

    // ---- helpers

    JsonNode awaitGeneration(String id) throws InterruptedException {
        for (int i = 0; i < 1000; i++) {
            JsonNode view = get("/api/v1/generations/" + id).json();
            if (!view.get("state").asText().equals("running")) {
                return view;
            }
            Thread.sleep(10);
        }
        throw new AssertionError("The generation did not end");
    }

    Response rawEvents(String id) throws IOException, InterruptedException {
        HttpResponse<String> response = client.send(HttpRequest.newBuilder(URI.create(url("/api/v1/generations/" + id
                + "/events"))).header("Cookie", "workbench-token=" + TOKEN).header("Accept", "text/event-stream").build(),
                HttpResponse.BodyHandlers.ofString());
        return new Response(response.statusCode(), response.headers().map(), response.body());
    }
}
