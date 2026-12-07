package at.hl7.testing.runner.lab;

import at.hl7.testing.runner.core.model.FhirVersion;
import at.hl7.testing.runner.core.report.Outcome;
import at.hl7.testing.runner.lab.LabScript.Op;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * FHIRPath ({@code expression}) on responses of the lab server, on R4 and R5. The data is an AT Core Example Instance
 * ({@code testdata/r4/Example_Instances} or {@code r5}) that the TestScript creates on the server and reads back, so the
 * expressions run on what HAPI returns, not on the file. Where the runner or HAPI behaves in a way worth knowing, the test
 * says so in its name; copy one and change the expression to try your own. What differs between the versions' FHIRPath
 * engines is told apart by {@code lab.version()}.
 */
class FhirPathOnResourcesIT extends LabIT {

    private static final String SSN_SYSTEM = Examples.SSN_SYSTEM;

    private static String genderAddition() {
        return lab.server().atCoreProfile("at-core-ext-gender-administrativeGenderAddition");
    }

    @Test
    void valuesOfAResource() {
        lab.run(LabScript.named("fhirpath-values")
                .fixture("patient", "Patient/HL7ATCorePatientExample03-deceasedBoolean")
                .read("patient")
                .status(200)
                .expression("Patient.name.family", "Bucher")
                .expression("Patient.name.given.first()", "Muster")
                .expression("Patient.name.given.last()", "Andreas")
                .expression("Patient.name.given.count()", "2")
                .expression("Patient.name.given.count()", Op.GREATER_THAN, "1")
                .expression("Patient.name.given.join(' ')", "Muster Andreas")
                .expression("Patient.identifier.where(system = '" + SSN_SYSTEM + "').value", "1111241261")
                .expression("Patient.identifier.type.coding.code", "SS")
                .expression("Patient.meta.profile", lab.server().atCoreProfile("at-core-patient"))
                .expression("Patient.deceased", "true")
                .expression("Patient.name.prefix", Op.NOT_EMPTY)
                .expression("Patient.photo", Op.EMPTY)).assertPassed();
    }

    @Test
    void stringFunctionsAndBooleanExpressions() {
        lab.run(LabScript.named("fhirpath-functions")
                .fixture("patient", "Patient/HL7ATCorePatientExample03-deceasedBoolean")
                .read("patient")
                .expression("Patient.name.family.upper()", "BUCHER")
                .expression("Patient.name.family.length()", "6")
                .expression("Patient.name.family.matches('^B.*r$')", "true")
                .expression("Patient.name.given.count() > 1", "true")
                .expression("Patient.birthDate > @1990-01-01", "true")
                .expression("Patient.where(birthDate < @1991-01-01 and gender = 'male').exists()", "true")
                .expression("Patient.name.where(family = 'Bucher').given.last()", "Andreas")
                .expression("name.family", "Bucher")             // the resource type may be left out
                .expression("%resource.id", Op.NOT_EMPTY)).assertPassed();
    }

    @Test
    void extensionsAreFoundByTheirUrl() {
        lab.run(LabScript.named("fhirpath-extensions")
                .fixture("patient", "Patient/HL7ATCorePatientExample06-GenderExtension")
                .read("patient")
                .expression("Patient.gender", "other")
                .expression("Patient.gender.extension.url", genderAddition())
                .expression("Patient.gender.extension.value.code", "D")
                .expression("Patient.gender.extension.where(url = '" + genderAddition() + "').value.display", "Divers")
                .expression("Patient.gender.extension('" + genderAddition() + "').value.code", "D")).assertPassed();
    }

    @Test
    void datesAreComparedAsDatesAndNotAsText() {
        lab.run(LabScript.named("fhirpath-dates")
                .fixture("patient", "Patient/HL7ATCorePatientExample02-deceasedTime")
                .read("patient")
                .expression("Patient.birthDate", "1990-12-24")
                .expression("Patient.birthDate", Op.GREATER_THAN, "1990-01-01")
                .expression("Patient.birthDate", Op.LESS_THAN, "2000-01-01")
                // 2019-01-14T17:22:00+10:00 is 07:22 UTC: after midnight UTC, before 08:00 UTC
                .expression("Patient.deceased", Op.GREATER_THAN, "2019-01-14T00:00:00Z")
                .expression("Patient.deceased", Op.LESS_THAN, "2019-01-14T08:00:00Z")
                .expression("Patient.deceased", "2019-01-14T07:22:00Z")).assertPassed();
    }

    @Test
    void datesOfDifferentPrecisionCannotBeCompared() {
        LabResult result = lab.run(LabScript.named("fhirpath-date-precision")
                .fixture("patient", "Patient/HL7ATCorePatientExample03-deceasedBoolean")
                .read("patient")
                .expression("Patient.birthDate", Op.GREATER_THAN, "1990-12"));

        // a FAIL of the assertion, not an ERROR: the runner checked and the comparison has no answer (ADR-0016)
        assertThat(result.outcome()).isEqualTo(Outcome.FAIL);
        assertThat(result.assertion("Patient.birthDate").message()).contains("cannot be compared");
    }

    @Test
    void severalValuesCannotBeComparedWithEquals() {
        LabResult result = lab.run(LabScript.named("fhirpath-several-values")
                .fixture("patient", "Patient/HL7ATCorePatientExample03-deceasedBoolean")
                .read("patient")
                .expression("Patient.name.given", "Muster"));

        // an expression that gives a list needs first(), count(), join(...) or a filter before it is compared; the
        // failure message shows the values the expression gave
        assertThat(result.outcome()).isEqualTo(Outcome.FAIL);
        assertThat(result.assertion("Patient.name.given").message())
                .contains("returned 2 values where one was expected: [Muster, Andreas]");
    }

    /**
     * What the HAPI FHIRPath engines of R4 and R5 make of {@code ofType}: both reject it (with an error code of their own),
     * {@code is} works.
     */
    @Test
    void ofTypeIsRejectedByTheHapiEnginesButIsWorks() {
        LabResult ofType = lab.run(LabScript.named("fhirpath-oftype")
                .fixture("patient", "Patient/HL7ATCorePatientExample03-deceasedBoolean")
                .read("patient")
                .expression("Patient.deceased.ofType(boolean)", "true"));
        assertThat(ofType.outcome()).isEqualTo(Outcome.ERROR);
        assertThat(ofType.assertion("ofType").message())
                .contains("The type FHIR.boolean is not valid")
                .contains(lab.version() == FhirVersion.R5 ? "HAPI-0198" : "HAPI-0255");

        lab.run(LabScript.named("fhirpath-is")
                .fixture("patient", "Patient/HL7ATCorePatientExample03-deceasedBoolean")
                .read("patient")
                .expression("Patient.deceased is boolean", "true")
                .expression("Patient.deceased.is(boolean)", "true")).assertPassed();
    }

    /** The narrative of a resource: its XHTML in R4, no value in R5 (an assertion on it sees {@code null}). */
    @Test
    void theNarrativeIsTextInR4ButHasNoValueInR5() {
        LabResult result = lab.run(LabScript.named("fhirpath-narrative")
                .fixture("patient", "Patient/HL7ATCorePatientExample03-deceasedBoolean")
                .read("patient")
                .expression("Patient.text.status", "generated")
                .expression("Patient.text.div", Op.CONTAINS, "Generated Narrative"));

        if (lab.version() == FhirVersion.R4) {
            assertThat(result.outcome()).isEqualTo(Outcome.PASS);
        } else {
            assertThat(result.outcome()).isEqualTo(Outcome.FAIL);
            assertThat(result.assertion("Patient.text.div").message()).contains("Expected 'null' to contain");
        }
    }

    @Test
    void anExpressionOfOneResponseAgainstAnother() {
        lab.run(LabScript.named("fhirpath-compare-responses")
                .body("new", "Patient/HL7ATCorePatientExample01")
                .create("new").as("created").status(201)
                .variableFromExpression("id", "Patient.id", "created")
                .read("Patient", "${id}").as("read").status(200)
                .expressionSameAs("Patient.name.family", "created", "Patient.name.family")
                .expressionSameAs("Patient.identifier.value.first()", "created", "Patient.identifier.value.first()")
                .expressionSameAs("Patient.id", "created", "Patient.id")
                .delete("Patient", "${id}").statusIn("200,204")).assertPassed();
    }

    @Test
    void aValueOfOneResponseGoesIntoTheNextRequest() {
        lab.run(LabScript.named("fhirpath-variables")
                .body("new", "Patient/HL7ATCorePatientExample01")
                .create("new").as("created")
                .variableFromExpression("id", "Patient.id", "created")
                .variableFromExpression("ssn", "Patient.identifier.where(system = '" + SSN_SYSTEM + "').value", "created")
                .variableFromHeader("where", "Location", "created")
                .search("Patient", "?identifier=" + SSN_SYSTEM + "|${ssn}")
                .expression("Bundle.total", "1")
                .expression("Bundle.entry.resource.id", "${id}")
                .header("Content-Type", Op.CONTAINS, "json")
                .on("created").header("Location", Op.CONTAINS, "/Patient/${id}/_history/1")
                .delete("Patient", "${id}").statusIn("200,204")).assertPassed();
    }
}
