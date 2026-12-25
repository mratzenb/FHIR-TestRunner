package at.hl7.testing.runner.workbench.web;

import com.fasterxml.jackson.databind.JsonNode;

/** What the API tests share. */
abstract class ApiTestBase extends WebTestSupport {

    static final String PATIENT = """
            {"resourceType":"Patient","id":"1","name":[{"family":"Muster","given":["Andreas","Max"]}],
             "birthDate":"1990-12-24"}""";

    /** The request that starts a run of one suite against its own server. */
    static String start(String suite) {
        return "{\"suites\":[\"" + suite + "\"],\"mode\":\"run\",\"testScripts\":[],\"tests\":[],\"options\":{},\"secrets\":{}}";
    }

    /** The run {@code id} when it has ended. */
    JsonNode await(String id) throws InterruptedException {
        for (int i = 0; i < 3000; i++) {
            JsonNode view = get("/api/v1/runs/" + id).json();
            String state = view.get("state").asText();
            if (!state.equals("running") && !state.equals("stopping")) {
                return view;
            }
            Thread.sleep(10);
        }
        throw new AssertionError("The run did not end");
    }
}
