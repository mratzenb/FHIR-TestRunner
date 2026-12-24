package at.hl7.testing.runner.workbench;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** The TestScripts and fixtures the authoring tests use: small, R4, and none of them is AT Core (ADR-0036). */
public final class Samples {

    public static final String PATIENT = """
            {"resourceType":"Patient","id":"pat-1","name":[{"family":"Muster","given":["Anna"]}],
             "managingOrganization":{"reference":"Organization/org-1"}}""";
    public static final String ORGANIZATION = """
            {"resourceType":"Organization","id":"org-1","name":"Burgers"}""";

    private Samples() {
    }

    /**
     * An R4 TestScript that creates the fixture {@code fixtureReference} and asserts the status.
     *
     * @param profile the canonical URL of a profile to declare as {@code example-profile}, or {@code null}
     */
    public static String testScript(String id, String fixtureReference, String profile) {
        String declared = profile == null ? "" : """
                "profile":[{"id":"example-profile","reference":"%s"}],""".formatted(profile);
        String validate = profile == null ? "" : """
                ,{"assert":{"direction":"response","validateProfileId":"example-profile","warningOnly":false}}""";
        return """
                {"resourceType":"TestScript","id":"%1$s","url":"http://example.org/TestScript/%1$s","name":"%2$s",
                 "status":"draft",%3$s
                 "fixture":[{"id":"patient","autocreate":false,"autodelete":false,
                             "resource":{"reference":"%4$s"}}],
                 "test":[{"id":"t1","name":"create","action":[
                   {"operation":{"type":{"system":"http://terminology.hl7.org/CodeSystem/testscript-operation-codes",
                                         "code":"create"},"resource":"Patient","sourceId":"patient",
                                 "responseId":"created"}},
                   {"assert":{"direction":"response","responseCode":"201","warningOnly":false}}%5$s]}]}"""
                .formatted(id, id.replaceAll("[^A-Za-z0-9]", ""), declared, fixtureReference, validate);
    }

    /** The same for a TestScript that needs no file: its fixture is contained. */
    public static String containedTestScript(String id) {
        return """
                {"resourceType":"TestScript","id":"%1$s","url":"http://example.org/TestScript/%1$s","name":"%2$s",
                 "status":"draft","contained":[{"resourceType":"Patient","id":"pat","name":[{"family":"Muster"}]}],
                 "fixture":[{"id":"patient","autocreate":false,"autodelete":false,"resource":{"reference":"#pat"}}],
                 "test":[{"id":"t1","name":"create","action":[
                   {"operation":{"type":{"system":"http://terminology.hl7.org/CodeSystem/testscript-operation-codes",
                                         "code":"create"},"resource":"Patient","sourceId":"patient"}},
                   {"assert":{"direction":"response","responseCode":"201","warningOnly":false}}]}]}"""
                .formatted(id, id.replaceAll("[^A-Za-z0-9]", ""));
    }

    /**
     * An R4 TestScript for several servers (ADR-0019): it declares the destinations 1 and 2 and asks each for its
     * CapabilityStatement; it needs no fixture.
     */
    public static String twoServersTestScript(String id) {
        String capabilities = """
                {"operation":{"type":{"system":"http://terminology.hl7.org/CodeSystem/testscript-operation-codes",
                                      "code":"capabilities"},"destination":%d}},
                {"assert":{"direction":"response","responseCode":"200","warningOnly":false}}""";
        String destination = """
                {"index":%d,"profile":{"system":"http://terminology.hl7.org/CodeSystem/testscript-profile-destination-types",
                                      "code":"FHIR-Server"}}""";
        return """
                {"resourceType":"TestScript","id":"%1$s","url":"http://example.org/TestScript/%1$s","name":"%2$s",
                 "status":"draft","destination":[%3$s,%4$s],
                 "test":[{"id":"t1","name":"both","action":[%5$s,%6$s]}]}"""
                .formatted(id, id.replaceAll("[^A-Za-z0-9]", ""), destination.formatted(1), destination.formatted(2),
                        capabilities.formatted(1), capabilities.formatted(2));
    }

    /** Writes a file, creating the folder. */
    public static void write(Path folder, String name, String text) {
        try {
            Files.createDirectories(folder);
            Files.writeString(folder.resolve(name), text);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
