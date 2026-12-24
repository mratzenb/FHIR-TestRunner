package at.hl7.testing.runner.workbench.e2e;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** The TestScripts and fixtures of the browser tests: small, R4, and none of them is AT Core (ADR-0036). */
final class Samples {

    static final String PATIENT = RunningWorkbench.PATIENT;
    static final String ORGANIZATION = """
            {"resourceType":"Organization","id":"org-1","name":"Burgers"}""";

    private Samples() {
    }

    /** A TestScript that creates the fixture found at {@code fixtureReference} and asserts the status. */
    static String testScript(String id, String fixtureReference) {
        return """
                {"resourceType":"TestScript","id":"%1$s","url":"http://example.org/TestScript/%1$s","name":"%2$s",
                 "status":"draft",
                 "fixture":[{"id":"patient","autocreate":false,"autodelete":false,"resource":{"reference":"%3$s"}}],
                 "test":[{"id":"t1","name":"create","action":[
                   {"operation":{"type":{"system":"http://terminology.hl7.org/CodeSystem/testscript-operation-codes",
                                         "code":"create"},"resource":"Patient","sourceId":"patient"}},
                   {"assert":{"direction":"response","responseCode":"201","warningOnly":false}}]}]}"""
                .formatted(id, id.replaceAll("[^A-Za-z0-9]", ""), fixtureReference);
    }

    /** A TestScript for two servers (ADR-0019): it asks the destinations 1 and 2 for their CapabilityStatement. */
    static String twoServersTestScript(String id) {
        String system = "http://terminology.hl7.org/CodeSystem/testscript-operation-codes";
        String profile = "http://terminology.hl7.org/CodeSystem/testscript-profile-destination-types";
        String capabilities = """
                {"operation":{"type":{"system":"%s","code":"capabilities"},"destination":%d}},
                {"assert":{"direction":"response","responseCode":"200","warningOnly":false}}""";
        String destination = """
                {"index":%d,"profile":{"system":"%s","code":"FHIR-Server"}}""";
        return """
                {"resourceType":"TestScript","id":"%1$s","url":"http://example.org/TestScript/%1$s","name":"%2$s",
                 "status":"draft","destination":[%3$s,%4$s],
                 "test":[{"id":"t1","name":"both","action":[%5$s,%6$s]}]}"""
                .formatted(id, id.replaceAll("[^A-Za-z0-9]", ""), destination.formatted(1, profile),
                        destination.formatted(2, profile), capabilities.formatted(system, 1), capabilities.formatted(system, 2));
    }

    /** Writes a file, creating the folder. */
    static void write(Path folder, String name, String text) {
        try {
            Files.createDirectories(folder);
            Files.writeString(folder.resolve(name), text);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
