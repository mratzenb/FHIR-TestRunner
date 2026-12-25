package at.hl7.testing.runner.lab;

import at.hl7.testing.runner.core.model.FhirVersion;
import at.hl7.testing.runner.lab.LabScript.Op;
import at.hl7.testing.runner.testsupport.SampleData;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.io.IOException;
import java.nio.file.Files;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * What the lab server does with the HL7 AT Core profiles it has installed, as the runner sees it: the profile of a
 * resource type is applied to a resource that claims it ({@code meta.profile}); a resource that breaks it is answered
 * with 422 and an OperationOutcome, which is the response the expressions and paths of the other tests get to work on.
 * The same on R4 and R5, each with the profiles of its own folder of {@code testdata} ({@code …/core/r4/…} and
 * {@code …/core/r5/…}).
 *
 * <p>A resource that claims no profile is accepted as it is: the server does not make a resource type require its
 * AT Core profile.
 */
class AtCoreProfilesIT extends LabIT {

    private static String profile(String id) {
        return lab.server().atCoreProfile(id);
    }

    static Stream<Arguments> atCoreExamples() {
        return Stream.of(
                Arguments.of("Patient/HL7ATCorePatientExample01", "at-core-patient"),
                Arguments.of("Organization/HL7ATCoreOrganizationExample01", "at-core-organization"),
                Arguments.of("Location/HL7ATCoreLocationGraz", "at-core-location"),
                Arguments.of("HealthcareService/HealthcareServiceRheumatologyExample", "at-core-HealthcareService"),
                Arguments.of("Practitioner/HL7ATCorePractitionerExample01", "at-core-practitioner"),
                Arguments.of("PractitionerRole/HL7ATCorePractitionerRoleExample01", "at-core-practitionerRole"),
                Arguments.of("RelatedPerson/RelatedPersonMartinGruber", "at-core-related-person"));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("atCoreExamples")
    void everyResourceTypeWithAProfileAcceptsItsExampleAndKeepsTheClaim(String example, String profileId) {
        String type = example.substring(0, example.indexOf('/'));
        lab.run(LabScript.named("atcore-" + type)
                .body("new", example)
                .create("new").as("created")
                .status(201)
                .header("Location", Op.CONTAINS, "/" + type + "/")
                .header("ETag", "W/\"1\"")
                .expression(type + ".meta.profile", profile(profileId))
                .expression(type + ".meta.versionId", "1")
                .variableFromExpression("id", type + ".id", "created")
                .delete(type, "${id}").statusIn("200,204")).assertPassed();
    }

    @Test
    void theServerAnnouncesTheProfilesPerResourceType() {
        String atCore = "$this.startsWith('https://fhir.hl7.at/')";
        boolean r5 = lab.version() == FhirVersion.R5;
        lab.run(LabScript.named("atcore-capabilities")
                .capabilities()
                .status(200)
                .expression("CapabilityStatement.fhirVersion", lab.version().release())
                .expression("CapabilityStatement.rest.resource.where(type = 'Patient').supportedProfile",
                        profile("at-core-patient"))
                .expression("CapabilityStatement.rest.resource.where(type = 'Organization').supportedProfile",
                        profile("at-core-organization"))
                .expression("CapabilityStatement.rest.resource.where(type = 'Patient').interaction.code.join(',')",
                        Op.CONTAINS, "create")
                // no AT Core profile for a type that has none ...
                .expression("CapabilityStatement.rest.resource.where(type = 'Observation')"
                        + ".supportedProfile.where(" + atCore + ").exists()", "false")
                // ... but HAPI R5 announces the profiles of the specification too (R4 only the installed ones)
                .expression("CapabilityStatement.rest.resource.where(type = 'Observation').supportedProfile"
                        + ".where($this = 'http://hl7.org/fhir/StructureDefinition/vitalsigns').exists()",
                        String.valueOf(r5))).assertPassed();
    }

    @Test
    void aPatientThatBreaksTheProfileItClaimsIsRefused() {
        lab.run(LabScript.named("atcore-nonconformant")
                .inlineBody("bad", Examples.patientWithTwoSocialSecurityNumbers(lab.server(), true))   // two social security numbers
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
                .path("$.issue[?(@.severity=='error')].diagnostics", Op.CONTAINS,
                        "(from " + profile("at-core-patient"))
                .path("$.issue[?(@.severity=='error')].location[0]", "Patient")).assertPassed();
    }

    /** The exercise of docs/wiki/fhir-testing.md: its fixture is refused as shipped, and accepted with one social security number. */
    @Test
    void thePatientOfTheFirstExerciseIsRefusedUntilItHasOneSocialSecurityNumber() throws IOException {
        assumeTrue(lab.version() == FhirVersion.R4, "the exercise is FHIR R4");
        String shipped = Files.readString(SampleData.root().resolveSibling("workbench-demo")
                .resolve("first-failure/Example_Instances/Patient-first-patient.json"));
        ObjectNode corrected = (ObjectNode) new ObjectMapper().readTree(shipped);
        ((ArrayNode) corrected.get("identifier")).remove(1);

        lab.run(LabScript.named("first-exercise")
                .inlineBody("shipped", shipped)
                .inlineBody("corrected", corrected.toString())
                .create("shipped")
                .status(422)
                .expression("OperationOutcome.issue.where(severity = 'error').diagnostics", Op.CONTAINS,
                        "Patient.identifier:socialSecurityNumber: max allowed = 1, but found 2")
                .create("corrected").as("created")
                .status(201)
                .expression("Patient.name.family", "Muster")
                .variableFromExpression("id", "Patient.id", "created")
                .read("Patient", "does-not-exist").status(404)
                .delete("Patient", "${id}").statusIn("200,204")).assertPassed();
    }

    @Test
    void validateAnswersLikeACreateButStoresNothing() {
        lab.run(LabScript.named("atcore-validate")
                .body("ok", "Patient/HL7ATCorePatientExample03-deceasedBoolean")
                .inlineBody("bad", Examples.patientWithTwoSocialSecurityNumbers(lab.server(), true))
                .validate("ok").status(200)
                .expression("OperationOutcome.issue.where(severity = 'error').count()", "0")
                .expression("OperationOutcome.issue.severity.distinct()", "warning")   // e.g. a value set not on the server
                .validate("bad").status(422)
                .expression("OperationOutcome.issue.where(severity = 'error').count()", "1")
                .search("Patient", "?identifier=" + Examples.SSN_SYSTEM + "|1234010180&_summary=count")
                .expression("Bundle.total", "0")).assertPassed();
    }

    @Test
    void aResourceThatClaimsNoProfileIsAcceptedWhatItContains() {
        lab.run(LabScript.named("atcore-no-claim")
                .inlineBody("p", Examples.patientWithTwoSocialSecurityNumbers(lab.server(), false))
                .create("p").as("created")
                .status(201)
                .expression("Patient.meta.profile", Op.EMPTY)
                .variableFromExpression("id", "Patient.id", "created")
                .delete("Patient", "${id}").statusIn("200,204")).assertPassed();
    }

    @Test
    void theSameResourceWithTheClaimIsRefused() {
        lab.run(LabScript.named("atcore-claim")
                .inlineBody("p", Examples.patientWithTwoSocialSecurityNumbers(lab.server(), true))
                .create("p")
                .status(422)
                .expression("OperationOutcome.issue.where(severity = 'error').diagnostics", Op.CONTAINS,
                        "max allowed = 1")).assertPassed();
    }
}
