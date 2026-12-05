package at.hl7.testing.runner.lab;

import at.hl7.testing.runner.lab.LabScript.Op;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.stream.Stream;

/**
 * What the lab server does with the HL7 AT Core profiles it has installed, as the runner sees it: the profile of a
 * resource type is applied to a resource that claims it ({@code meta.profile}); a resource that breaks it is answered
 * with 422 and an OperationOutcome, which is the response the expressions and paths of the other tests get to work on.
 *
 * <p>A resource that claims no profile is accepted as it is: the server does not make a resource type require its
 * AT Core profile.
 */
class AtCoreProfilesIT extends LabIT {

    private static final String PATIENT_PROFILE = "https://fhir.hl7.at/core/r4/StructureDefinition/at-core-patient";
    private static final String SSN_SYSTEM = "urn:oid:1.2.40.0.10.1.4.3.1";

    static Stream<Arguments> atCoreExamples() {
        String base = "https://fhir.hl7.at/core/r4/StructureDefinition/";
        return Stream.of(
                Arguments.of("Patient/HL7ATCorePatientExample01", base + "at-core-patient"),
                Arguments.of("Organization/HL7ATCoreOrganizationExample01", base + "at-core-organization"),
                Arguments.of("Location/HL7ATCoreLocationGraz", base + "at-core-location"),
                Arguments.of("HealthcareService/HealthcareServiceRheumatologyExample", base + "at-core-HealthcareService"),
                Arguments.of("Practitioner/HL7ATCorePractitionerExample01", base + "at-core-practitioner"),
                Arguments.of("PractitionerRole/HL7ATCorePractitionerRoleExample01", base + "at-core-practitionerRole"),
                Arguments.of("RelatedPerson/RelatedPersonMartinGruber", base + "at-core-related-person"));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("atCoreExamples")
    void everyResourceTypeWithAProfileAcceptsItsExampleAndKeepsTheClaim(String example, String profile) {
        String type = example.substring(0, example.indexOf('/'));
        lab.run(LabScript.named("atcore-" + type)
                .body("new", example)
                .create("new").as("created")
                .status(201)
                .header("Location", Op.CONTAINS, "/" + type + "/")
                .header("ETag", "W/\"1\"")
                .expression(type + ".meta.profile", profile)
                .expression(type + ".meta.versionId", "1")
                .variableFromExpression("id", type + ".id", "created")
                .delete(type, "${id}").statusIn("200,204")).assertPassed();
    }

    @Test
    void theServerAnnouncesTheProfilesPerResourceType() {
        lab.run(LabScript.named("atcore-capabilities")
                .capabilities()
                .status(200)
                .expression("CapabilityStatement.fhirVersion", "4.0.1")
                .expression("CapabilityStatement.rest.resource.where(type = 'Patient').supportedProfile", PATIENT_PROFILE)
                .expression("CapabilityStatement.rest.resource.where(type = 'Organization').supportedProfile",
                        "https://fhir.hl7.at/core/r4/StructureDefinition/at-core-organization")
                .expression("CapabilityStatement.rest.resource.where(type = 'Patient').interaction.code.join(',')",
                        Op.CONTAINS, "create")
                .expression("CapabilityStatement.rest.resource.where(type = 'Observation').supportedProfile", Op.EMPTY)
        ).assertPassed();
    }

    @Test
    void aPatientThatBreaksTheProfileItClaimsIsRefused() {
        lab.run(LabScript.named("atcore-nonconformant")
                .body("bad", "Patient/HL7ATCorePatientNonConformantTestExample")   // two social security numbers
                .create("bad")
                .status(422)
                .contentType("json")
                .header("Location", Op.EMPTY)
                .expression("OperationOutcome.issue.where(severity = 'error').count()", "1")
                .expression("OperationOutcome.issue.where(severity = 'error').diagnostics", Op.CONTAINS,
                        "Patient.identifier:socialSecurityNumber: max allowed = 1, but found 2")
                .expression("OperationOutcome.issue.where(severity = 'error').expression", "Patient")
                .expression("OperationOutcome.issue.where(severity = 'error').details.coding.code",
                        "Validation_VAL_Profile_Maximum")
                .expression("OperationOutcome.issue.where(severity = 'error').code", "processing")
                .path("$.issue[0].severity", "error")
                .path("$.issue[?(@.severity=='error')].diagnostics", Op.CONTAINS, "(from " + PATIENT_PROFILE)
                .path("$.issue[?(@.severity=='error')].location[0]", "Patient")).assertPassed();
    }

    @Test
    void validateAnswersLikeACreateButStoresNothing() {
        lab.run(LabScript.named("atcore-validate")
                .body("ok", "Patient/HL7ATCorePatientExample03-deceasedBoolean")
                .body("bad", "Patient/HL7ATCorePatientNonConformantTestExample")
                .validate("ok").status(200)
                .expression("OperationOutcome.issue.where(severity = 'error').count()", "0")
                .expression("OperationOutcome.issue.severity.distinct()", "warning")   // e.g. a value set not on the server
                .validate("bad").status(422)
                .expression("OperationOutcome.issue.where(severity = 'error').count()", "1")
                .search("Patient", "?identifier=" + SSN_SYSTEM + "|1234010180&_summary=count")
                .expression("Bundle.total", "0")).assertPassed();
    }

    @Test
    void aResourceThatClaimsNoProfileIsAcceptedWhatItContains() {
        lab.run(LabScript.named("atcore-no-claim")
                .inlineBody("p", twoSocialSecurityNumbers(false))
                .create("p").as("created")
                .status(201)
                .expression("Patient.meta.profile", Op.EMPTY)
                .variableFromExpression("id", "Patient.id", "created")
                .delete("Patient", "${id}").statusIn("200,204")).assertPassed();
    }

    @Test
    void theSameResourceWithTheClaimIsRefused() {
        lab.run(LabScript.named("atcore-claim")
                .inlineBody("p", twoSocialSecurityNumbers(true))
                .create("p")
                .status(422)
                .expression("OperationOutcome.issue.where(severity = 'error').diagnostics", Op.CONTAINS,
                        "max allowed = 1")).assertPassed();
    }

    private static String twoSocialSecurityNumbers(boolean claimsAtCore) {
        return """
                {"resourceType": "Patient",
                 %s
                 "identifier": [
                   {"type": {"coding": [{"system": "http://terminology.hl7.org/CodeSystem/v2-0203", "code": "SS"}]},
                    "system": "%s", "value": "1234010180"},
                   {"type": {"coding": [{"system": "http://terminology.hl7.org/CodeSystem/v2-0203", "code": "SS"}]},
                    "system": "%s", "value": "5678010180"}],
                 "name": [{"family": "Claim"}]}
                """.formatted(claimsAtCore ? "\"meta\": {\"profile\": [\"" + PATIENT_PROFILE + "\"]}," : "",
                SSN_SYSTEM, SSN_SYSTEM);
    }
}
