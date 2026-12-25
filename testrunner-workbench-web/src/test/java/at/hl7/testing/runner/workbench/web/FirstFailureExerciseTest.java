package at.hl7.testing.runner.workbench.web;

import at.hl7.testing.runner.testsupport.InMemoryFhirServer;
import at.hl7.testing.runner.testsupport.SampleData;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The exercise of docs/wiki/fhir-testing.md, step by step through the API the pages use: the suite
 * {@code workbench-demo/first-failure} as it is shipped ends in an {@code error}, with the corrected fixture in a {@code fail}, with
 * the corrected assertion in a {@code pass}. The messages the page quotes are those of the runs. That the server of the demo
 * refuses the fixture and accepts the corrected one is tested against that server, in the server lab.
 */
class FirstFailureExerciseTest extends ApiTestBase {

    private static final Path REPOSITORY = SampleData.root().getParent();
    private static final Path EXERCISE = REPOSITORY.resolve("workbench-demo/first-failure");
    private static final String FIXTURE = "Patient-first-patient.json";
    private static final String TEST_SCRIPT = "TestScript-first-patient.json";
    private static final String REFUSED = "Patient.identifier:socialSecurityNumber: max allowed = 1, but found 2";

    private final String page = page();

    @Test
    void theExerciseGoesFromAnErrorToAFailToAPass() throws Exception {
        String refusing = unique("srv");
        String accepting = unique("srv");
        try (InMemoryFhirServer atCore = fhirServer(refusing); InMemoryFhirServer server = fhirServer(accepting)) {
            atCore.on("POST", "/Patient", InMemoryFhirServer.Answer.json(422, "{\"resourceType\":\"OperationOutcome\",\"issue\":"
                    + "[{\"severity\":\"error\",\"code\":\"processing\",\"diagnostics\":\"" + REFUSED + "\"}]}"));
            String suite = suite(refusing);

            // 1: the fixture is refused, so nothing was tested
            String first = post("/api/v1/runs", start(suite)).json().get("id").asText();
            JsonNode refused = testScript(first);
            assertThat(outcomes(refused)).containsExactly(Map.entry("Setup", "error"), Map.entry("Read", "skip"),
                    Map.entry("Unknown", "skip"), Map.entry("Teardown", "pass"));
            JsonNode message = refused.get("phases").get(0).get("messages").get(0);
            assertThat(message.get("fixture").asText()).isEqualTo("patient");
            assertThat(message.get("text").asText()).contains(REFUSED);
            assertQuoted(message.get("text").asText().replaceFirst(" \\{.*", ""));
            assertQuoted(REFUSED);
            assertThat(get("/api/v1/runs/" + first + "/exchanges/" + message.get("requestId").asText()).json()
                    .get("response").asText()).contains("422", REFUSED);

            // 2: one social security number, as the page says; the server creates the patient, and one assertion fails
            put("/api/v1/suites/" + suite + "/fixtures/" + FIXTURE, FIXTURE, withOneSocialSecurityNumber());
            JsonNode failed = testScript(post("/api/v1/runs", startOn(suite, accepting)).json().get("id").asText());
            assertThat(outcomes(failed)).containsExactly(Map.entry("Setup", "pass"), Map.entry("Read", "pass"),
                    Map.entry("Unknown", "fail"), Map.entry("Teardown", "pass"));
            JsonNode assertion = failed.get("phases").get(2).get("actions").get(1);
            assertThat(assertion.get("outcome").asText()).isEqualTo("fail");
            assertQuoted(assertion.get("message").asText());

            // 3: the specification says 404 for an unknown resource
            String corrected = Files.readString(EXERCISE.resolve("Test_Scripts").resolve(TEST_SCRIPT))
                    .replace("\"responseCode\": \"400\"", "\"responseCode\": \"404\"");
            put("/api/v1/suites/" + suite + "/testscripts/" + TEST_SCRIPT, TEST_SCRIPT, corrected);
            JsonNode passed = testScript(post("/api/v1/runs", startOn(suite, accepting)).json().get("id").asText());
            assertThat(passed.get("outcome").asText()).as(passed.toString()).isEqualTo("pass");
            assertThat(server.requestLines()).as("each run creates its patient and deletes it").containsExactly(
                    "POST /Patient", "GET /Patient/1", "GET /Patient/does-not-exist", "DELETE /Patient/1",
                    "POST /Patient", "GET /Patient/2", "GET /Patient/does-not-exist", "DELETE /Patient/2");
        }
    }

    /** The page explains the TestScript of the exercise: what it shows of it is in the file. */
    @Test
    void thePageShowsTheTestScriptOfTheExercise() throws IOException {
        String testScript = Files.readString(EXERCISE.resolve("Test_Scripts").resolve(TEST_SCRIPT)).replaceAll("\\s+", "");
        List<String> shown = Stream.of(page.split("```json\n")).skip(1).map(part -> part.substring(0, part.indexOf("```")))
                .toList();

        assertThat(shown).isNotEmpty();
        for (String excerpt : shown) {
            for (String part : excerpt.replaceAll("\\s+", "").split("…")) {
                assertThat(testScript).as("the TestScript of the exercise").contains(part);
            }
        }
    }

    /** The exercise in the workspace of the tests, bound to the server. */
    private String suite(String server) throws IOException {
        String suite = unique("first-failure");
        for (String file : List.of("Example_Instances/" + FIXTURE, "Test_Scripts/" + TEST_SCRIPT)) {
            Path target = WORKSPACE.resolve(suite).resolve(file);
            Files.createDirectories(target.getParent());
            Files.copy(EXERCISE.resolve(file), target);
        }
        Response created = post("/api/v1/suites", "{\"name\":\"" + suite + "\",\"path\":\"" + suite
                + "\",\"fhirVersion\":\"R4\",\"igs\":[],\"server\":\"" + server + "\"}");
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        return suite;
    }

    private static String startOn(String suite, String server) throws IOException {
        return ((ObjectNode) JSON.readTree(start(suite))).put("server", server).toString();
    }

    private JsonNode testScript(String run) throws InterruptedException {
        return await(run).get("testScripts").get(0);
    }

    private void put(String path, String name, String text) {
        Response saved = put(path, JSON.createObjectNode().put("name", name).put("text", text).put("replace", false).toString());
        assertThat(saved.status()).as(saved.body()).isEqualTo(200);
    }

    private static String withOneSocialSecurityNumber() throws IOException {
        ObjectNode patient = (ObjectNode) JSON.readTree(Files.readString(EXERCISE.resolve("Example_Instances").resolve(FIXTURE)));
        ArrayNode identifiers = (ArrayNode) patient.get("identifier");
        assertThat(identifiers).as("the social security numbers of the shipped fixture").hasSize(2);
        identifiers.remove(1);
        return patient.toPrettyString();
    }

    private static List<Map.Entry<String, String>> outcomes(JsonNode testScript) {
        return StreamSupport.stream(testScript.get("phases").spliterator(), false)
                .map(phase -> Map.entry(phase.get("name").asText(), phase.get("outcome").asText())).toList();
    }

    private void assertQuoted(String message) {
        assertThat(page).as("the page quotes what the run says").contains(message);
    }

    private static String page() {
        try {
            return Files.readString(REPOSITORY.resolve("docs/wiki/fhir-testing.md"));
        } catch (IOException e) {
            throw new AssertionError("The page of the exercise cannot be read", e);
        }
    }
}
