package at.hl7.testing.runner.lab;

import at.hl7.testing.runner.core.report.Outcome;
import at.hl7.testing.runner.lab.LabScript.Op;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Paths on the response: JSONPath on a JSON body, XPath on an XML body. The runner picks the kind by the format of the
 * body, not by looking at the path, and evaluates XPath without namespaces. A path that finds several values cannot be
 * compared (as with FHIRPath); a path that finds nothing is {@link Op#EMPTY}.
 */
class PathsOnJsonAndXmlIT extends LabIT {

    private static final String SSN_SYSTEM = "urn:oid:1.2.40.0.10.1.4.3.1";

    @Test
    void jsonPathOnAJsonResponse() {
        lab.run(LabScript.named("jsonpath")
                .fixture("patient", "Patient/HL7ATCorePatientExample01")
                .read("patient")
                .contentType("json")
                .path("$.resourceType", "Patient")
                .path("$.name[0].family", "Mustermann")
                .path("$.name[0].given[0]", "Max")
                .path("$.identifier[?(@.system=='" + SSN_SYSTEM + "')].value", "1234010100")
                .path("$.identifier[?(@.value=='0815')].system", "urn:oid:1.2.3.4.5")
                .path("$.name[?(@.family =~ /Must.*/)].family", "Mustermann")   // a regular expression filter
                .path("$..family", "Mustermann")                           // recursive descent
                .path("name[0].family", "Mustermann")                      // the leading $ may be left out
                .path("$.telecom[?(@.system=='email')].value", "office@hl7.at")
                .path("$.address[0].city", "Linz")
                .path("$.identifier[0:2].value", Op.NOT_EMPTY)             // a slice: two values, so no equals
                .path("$.name[*].family", Op.NOT_EMPTY)
                .path("$.photo", Op.EMPTY)                                 // nothing found is empty, not an error
                .path("$.name[0]", Op.CONTAINS, "Mustermann")              // a complex element comes back as JSON text
        ).assertPassed();
    }

    /**
     * The path functions of JSONPath ({@code length()}, {@code size()}) find nothing in the runner: no error, so only an
     * {@code empty} assertion notices. {@code count()} of FHIRPath does the same job.
     */
    @Test
    void jsonPathFunctionsFindNothingButFhirPathCounts() {
        lab.run(LabScript.named("jsonpath-functions")
                .fixture("patient", "Patient/HL7ATCorePatientExample01")
                .read("patient")
                .path("$.identifier.length()", Op.EMPTY)
                .expression("Patient.identifier.count()", "4")).assertPassed();
    }

    @Test
    void xPathOnAnXmlResponseWithoutNamespaces() {
        LabResult result = lab.run(LabScript.named("xpath")
                .fixture("patient", "Patient/HL7ATCorePatientExample01")
                .read("patient").xml()
                .contentType("xml")
                .path("Patient/name/family", "Mustermann")                // element with a value attribute: its value
                .path("Patient/name/family/@value", "Mustermann")         // or the attribute itself
                .path("Patient/name/given", "Max")
                .path("Patient/identifier[system/@value='" + SSN_SYSTEM + "']/value", "1234010100")
                .path("//identifier[2]/value", "GH:oeLdSEb0l+8kSdJWjOYyYmnYki0=")
                .path("Patient/telecom[last()]/value", "+436501234567890")
                .path("count(Patient/identifier)", "4")                   // numbers are compared as whole numbers
                .path("string-length(Patient/name/family/@value)", "10")  // string functions need the attribute ...
                .path("contains(Patient/name/family/@value, 'Muster')", "true")
                .path("string-length(Patient/name/family)", "0")          // ... the element itself has no text
                .path("Patient/telecom[system/@value='email']/value", "office@hl7.at")
                .path("Patient/photo", Op.EMPTY)
                .expression("Patient.name.family", "Mustermann")          // FHIRPath reads XML as well
        ).assertPassed();

        // what was sent: the runner asked for XML
        assertThat(result.request("REQ-0002")).containsIgnoringCase("accept: application/fhir+xml");
        assertThat(result.response("REQ-0002")).containsIgnoringCase("content-type: application/fhir+xml");
    }

    @Test
    void theKindOfPathFollowsTheFormatOfTheBody() {
        // JSONPath on XML: not a valid XPath, an ERROR (the text of the reason depends on the JDK's language)
        LabResult jsonPathOnXml = lab.run(LabScript.named("path-kind-xml")
                .fixture("patient", "Patient/HL7ATCorePatientExample01")
                .read("patient").xml()
                .path("$.name[0].family", "Mustermann"));
        assertThat(jsonPathOnXml.outcome()).isEqualTo(Outcome.ERROR);
        assertThat(jsonPathOnXml.assertion("$.name[0].family").message()).contains("is no valid XPath");

        // XPath on JSON: JSONPath reads it as the name of a property that is not there, so nothing is found
        LabResult xPathOnJson = lab.run(LabScript.named("path-kind-json")
                .fixture("patient", "Patient/HL7ATCorePatientExample01")
                .read("patient")
                .path("Patient/name/family", "Mustermann"));
        assertThat(xPathOnJson.outcome()).isEqualTo(Outcome.FAIL);
        assertThat(xPathOnJson.assertion("Patient/name/family").message()).contains("got 'null'");
    }

    /** A wrong path on JSON, or one with a prefix on XML, finds nothing: {@code empty} would pass, {@code equals} fails. */
    @Test
    void xPathWithNamespacePrefixesFindsNothing() {
        LabResult prefixed = lab.run(LabScript.named("xpath-prefix")
                .fixture("patient", "Patient/HL7ATCorePatientExample01")
                .read("patient").xml()
                .path("f:Patient/f:name/f:family", "Mustermann"));

        assertThat(prefixed.outcome()).isEqualTo(Outcome.FAIL);
        assertThat(prefixed.assertion("f:Patient").message()).contains("got 'null'");
    }

    @Test
    void severalValuesCannotBeComparedWithEquals() {
        LabResult result = lab.run(LabScript.named("path-several-values")
                .fixture("patient", "Patient/HL7ATCorePatientExample03-deceasedBoolean")
                .read("patient")
                .path("$.name[0].given[*]", "Muster"));

        assertThat(result.outcome()).isEqualTo(Outcome.FAIL);
        assertThat(result.assertion("$.name[0].given[*]").message())
                .contains("returned 2 values where one was expected: [Muster, Andreas]");
    }

    @Test
    void aPathOfOneResponseAgainstAnother() {
        lab.run(LabScript.named("path-compare-responses")
                .body("new", "Patient/HL7ATCorePatientExample01")
                .create("new").as("created")
                .variableFromPath("id", "$.id", "created")
                .read("Patient", "${id}").as("json")
                .read("Patient", "${id}").xml().as("xml")
                // the same element in the JSON of one response and in the XML of the other
                .on("xml").pathSameAs("Patient/name/family", "json", "$.name[0].family")
                .delete("Patient", "${id}").statusIn("200,204")).assertPassed();
    }
}
