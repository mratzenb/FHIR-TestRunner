package at.hl7.testing.runner.lab;

import at.hl7.testing.runner.core.model.FhirVersion;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.AfterParameterizedClassInvocation;
import org.junit.jupiter.params.BeforeParameterizedClassInvocation;
import org.junit.jupiter.params.Parameter;

/**
 * The playground: change an expression, run the test, read what comes back. Nothing here asserts anything; the
 * {@link Probe} prints what the runner's own FHIRPath, JSONPath and XPath evaluators make of a real response from the
 * lab server, and the complete exchange is in {@code target/lab-results/<r4|r5>/probe/} (and in {@code wire.log}).
 *
 * <p>It runs once per FHIR version ({@link EachVersion}), so the output of a method is there for R4 and for R5 and the
 * two can be compared: each run starts with a line {@code [lab] probe on R5: …}. {@code -Dlab.versions=R5} runs one only.
 *
 * <p>Run one method from the editor's gutter, or the run configuration "Lab: playground". When an expression gives
 * what you want, make it an assertion (see {@link FhirPathOnResourcesIT}).
 */
@EachVersion
class PlaygroundIT {

    static Probe probe;

    /** The version of this run; JUnit needs a consumer of the argument, the probe is connected from it. */
    @Parameter
    FhirVersion version;

    @BeforeParameterizedClassInvocation
    static void connect(FhirVersion version) {
        probe = null;
        probe = Probe.connect(version);
    }

    @AfterParameterizedClassInvocation
    static void cleanUp() {
        if (probe != null) {
            probe.close(); // deletes the resources made with create()
            probe = null;
        }
    }

    @Test
    void fhirPathOnAResource() {
        Probe.Reply patient = probe.create("Patient/HL7ATCorePatientExample03-deceasedBoolean");
        String id = patient.fhirPath("Patient.id").getFirst().toString();
        Probe.Reply read = probe.get("Patient/" + id);

        read.fhirPath("Patient.name.family");
        read.fhirPath("Patient.name.given");
        read.fhirPath("Patient.name.given.first()");
        read.fhirPath("Patient.birthDate");
        read.fhirPath("Patient.deceased");                          // a choice type: deceasedBoolean
        read.tryFhirPath("Patient.deceased.ofType(boolean)");       // the HAPI engines of R4 and R5 do not accept this ...
        read.tryFhirPath("Patient.deceased.ofType(FHIR.boolean)");  // ... nor this
        read.tryFhirPath("Patient.deceased is boolean");
        read.tryFhirPath("Patient.deceased.is(boolean)");
        read.tryFhirPath("Patient.deceased.is(FHIR.boolean)");
        read.tryFhirPath("Patient.deceased as boolean");
        read.tryFhirPath("Patient.deceased.ofType(System.Boolean)");
        read.tryFhirPath("Patient.deceased.exists()");
        read.tryFhirPath("Patient.deceased = true");
        read.fhirPath("Patient.identifier.where(system = 'urn:oid:1.2.40.0.10.1.4.3.1').value");
        read.fhirPath("Patient.meta.profile");
        read.tryFhirPath("Patient.name.given.join(' ')");
        read.tryFhirPath("Patient.name.given.count() > 1");
        read.tryFhirPath("Patient.birthDate > @1990-01-01");
        read.tryFhirPath("Patient.birthDate.toString()");
        read.tryFhirPath("Patient.name.family.length()");
        read.tryFhirPath("Patient.name.family.upper()");
        read.tryFhirPath("Patient.name.family.matches('^B.*r$')");
        read.tryFhirPath("Patient.identifier.type.coding.code");
        read.tryFhirPath("Patient.extension");
        read.tryFhirPath("Patient.text.div");
        read.tryFhirPath("Patient.address.exists()");
        read.tryFhirPath("Patient.where(birthDate < @1991-01-01 and gender = 'male').exists()");
        read.tryFhirPath("name.family");                            // without the resource type
        read.tryFhirPath("%resource.id");
        read.tryFhirPath("Patient.name.first().family");
        read.tryFhirPath("Patient.name.where(family = 'Bucher').given.last()");
    }

    @Test
    void typesOfExtensionsAndDates() {
        probe.create("Patient/HL7ATCorePatientExample06-GenderExtension").fhirPath("Patient.id");
        Probe.Reply gender = probe.get("Patient?name=Musterperson");
        gender.tryFhirPath("Bundle.entry.resource.gender");
        gender.tryFhirPath("Bundle.entry.resource.gender.extension.url");
        gender.tryFhirPath("Bundle.entry.resource.gender.extension.value.code");
        String genderAddition = probe.atCoreProfile("at-core-ext-gender-administrativeGenderAddition");
        gender.tryFhirPath("Bundle.entry.resource.gender.extension.where(url = '" + genderAddition + "').value.code");
        gender.tryFhirPath("Bundle.entry.resource.gender.extension('" + genderAddition + "').value.code");
        gender.tryFhirPath("Bundle.entry.resource.ofType(Patient).gender");

        probe.create("Patient/HL7ATCorePatientExample02-deceasedTime").fhirPath("Patient.id");
        Probe.Reply dates = probe.get("Patient?name=Bauer");
        dates.tryFhirPath("Bundle.entry.resource.deceased");
        dates.tryFhirPath("Bundle.entry.resource.deceased.ofType(dateTime)");
        dates.tryFhirPath("Bundle.entry.resource.deceased > @2019-01-14T00:00:00Z");
        dates.tryFhirPath("Bundle.entry.resource.deceased.toString()");
        dates.tryFhirPath("Bundle.entry.resource.birthDate.toString()");
        dates.tryPath("$.entry[0].resource.deceasedDateTime");
    }

    @Test
    void jsonPathAndXPathCorners() {
        String id = probe.create("Patient/HL7ATCorePatientExample01").fhirPath("Patient.id").getFirst().toString();
        Probe.Reply json = probe.get("Patient/" + id);
        json.tryPath("$.identifier.length()");
        json.tryPath("$.identifier.size()");
        json.tryPath("$.identifier[*].system");
        json.tryPath("$.identifier[0:2].value");
        json.tryPath("$.identifier[-1:].value");
        json.tryPath("$..family");
        json.tryPath("$..value");
        json.tryPath("$['name'][0]['family']");
        json.tryPath("name[0].family");                        // without the leading $
        json.tryPath("$.name[?(@.family =~ /Must.*/)].family");
        json.tryPath("$.identifier[?(@.system && @.value)].value");
        json.tryPath("$.telecom[?(@.use=='work')].value");
        json.tryPath("$.identifier[?(@.value=='nope')].value");  // nothing found
        json.tryPath("$.name[0].given.length()");
        json.tryPath("Patient/name/family");                     // an XPath on JSON: nothing found, no error
        json.tryPath("$.name[0].family[");                       // a JSONPath that is invalid

        Probe.Reply xml = probe.getXml("Patient/" + id);
        xml.tryPath("Patient/name/family");
        xml.tryPath("//family");
        xml.tryPath("//identifier[2]/value");
        xml.tryPath("string-length(Patient/name/family)");
        xml.tryPath("concat(Patient/name/family, ', ', Patient/name/given)");
        xml.tryPath("contains(Patient/name/family, 'Muster')");
        xml.tryPath("count(//extension)");
        xml.tryPath("Patient/telecom/value");
        xml.tryPath("Patient/telecom[1]/value");
        xml.tryPath("Patient/telecom[last()]/value");
        xml.tryPath("f:Patient/f:name/f:family");                // a prefix: nothing found
        xml.tryPath("/*/name/family");
        xml.tryPath("Patient/name/family/text()");
        xml.tryPath("Patient/name[family/@value='Mustermann']/given/@value");
        xml.tryPath("Patient/text/div");                         // the narrative is XHTML
        xml.tryPath("Patient[");                                 // an XPath that is invalid
    }

    @Test
    void whatTheServerSaysAboutItsProfiles() {
        Probe.Reply metadata = probe.get("metadata");
        metadata.tryFhirPath("CapabilityStatement.fhirVersion");
        metadata.tryFhirPath("CapabilityStatement.software.name");
        metadata.tryFhirPath("CapabilityStatement.rest.resource.where(type = 'Patient').supportedProfile");
        metadata.tryFhirPath("CapabilityStatement.rest.resource.where(type = 'Patient').profile");
        metadata.tryFhirPath("CapabilityStatement.rest.resource.type.count()");
        metadata.tryFhirPath("CapabilityStatement.rest.resource.where(type = 'Patient').interaction.code");
        metadata.tryPath("$.rest[0].resource[?(@.type=='Patient')].searchParam[*].name");

        Probe.Reply profiles = probe.get("StructureDefinition?_elements=url&_count=50");
        profiles.tryFhirPath("Bundle.total");
        profiles.tryFhirPath("Bundle.entry.resource.url");
    }

    @Test
    void validateOperation() {
        validate("an AT Core Example Instance", probe.example("Patient/HL7ATCorePatientExample03-deceasedBoolean"));
        validate("two social security numbers", Examples.patientWithTwoSocialSecurityNumbers(probe.server(), true));
    }

    private static void validate(String what, String patient) {
        Probe.Reply outcome = probe.post("Patient/$validate", patient);
        System.out.println("$validate " + what + " -> " + outcome.status());
        outcome.tryFhirPath("OperationOutcome.issue.severity");
        outcome.tryFhirPath("OperationOutcome.issue.where(severity = 'error').diagnostics");
        outcome.tryFhirPath("OperationOutcome.issue.where(severity = 'error').expression");
    }

    @Test
    void jsonPathAndXPathOnTheSameResource() {
        Probe.Reply patient = probe.create("Patient/HL7ATCorePatientExample01");
        String id = patient.fhirPath("Patient.id").getFirst().toString();

        Probe.Reply json = probe.get("Patient/" + id);
        json.path("$.name[0].family");
        json.path("$.name[*].given[*]");
        json.path("$.identifier[?(@.system=='urn:oid:1.2.40.0.10.1.4.3.1')].value");
        json.path("$.address[0].extension");                       // a complex element comes back as JSON text

        Probe.Reply xml = probe.getXml("Patient/" + id);           // XPath without namespace prefixes
        xml.path("Patient/name/family");
        xml.path("Patient/name/given");
        xml.path("Patient/identifier[system/@value='urn:oid:1.2.40.0.10.1.4.3.1']/value");
        xml.path("count(Patient/identifier)");
        xml.fhirPath("Patient.name.family");                       // FHIRPath works on XML as well
    }

    @Test
    void aBundleOfASearch() {
        probe.create("Patient/HL7ATCorePatientExample01");
        probe.create("Patient/HL7ATCorePatientExample03-deceasedBoolean");

        Probe.Reply search = probe.get("Patient?_count=1&_total=accurate");
        search.fhirPath("Bundle.total");
        search.fhirPath("Bundle.entry.resource.name.family");
        search.fhirPath("Bundle.link.where(relation = 'next').exists()");
        search.path("$.total");
        search.path("$.entry[*].resource.id");
        search.path("$.link[?(@.relation=='next')].url");
    }

    @Test
    void whatHapiAnswersToANonConformantPatient() {
        Probe.Reply rejected = probe.post("Patient",
                Examples.patientWithTwoSocialSecurityNumbers(probe.server(), true));
        System.out.println("status " + rejected.status());
        rejected.fhirPath("OperationOutcome.issue.where(severity = 'error').diagnostics");
        rejected.fhirPath("OperationOutcome.issue.severity");
        rejected.path("$.issue[?(@.severity=='error')].diagnostics");
    }
}
