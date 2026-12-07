package at.hl7.testing.runner.lab;

import at.hl7.testing.runner.core.model.Body;
import at.hl7.testing.runner.core.model.FhirVersion;
import at.hl7.testing.runner.core.spi.FhirVersionRegistry;
import at.hl7.testing.runner.core.spi.ReadCheck;
import at.hl7.testing.runner.lab.LabScript.Op;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.StreamSupport;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** What {@link LabScript} writes for R4 and for R5; needs no server. */
class LabScriptTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    /** Every kind of step the builder has, so that the TestScript of each version has every element. */
    private static LabScript everyKindOfStep() {
        return LabScript.named("every-step")
                .fixture("patient", "Patient/HL7ATCorePatientExample01")
                .body("new", "Patient/HL7ATCorePatientExample03-deceasedBoolean")
                .inlineFixture("inline", "{\"resourceType\": \"Organization\", \"name\": \"Lab\"}")
                .read("patient").as("first").status(200).contentType("json")
                .header("ETag", Op.NOT_EMPTY)
                .expression("Patient.name.family", "Mustermann")
                .path("$.name[0].family", "Mustermann")
                .search("Patient", "?family=Mustermann").as("found")
                .expressionSameAs("Bundle.entry.resource.id", "first", "Patient.id")
                .variableFromExpression("id", "Bundle.entry.resource.id", "found")
                .variableFromPath("family", "$.entry[0].resource.name[0].family", "found")
                .variableFromHeader("where", "Location", "first")
                .read("Patient", "${id}").xml().as("xml")
                .pathSameAs("Patient/name/family/@value", "first", "$.name[0].family")
                .create("new").validate("new").capabilities().fetch("${where}")
                .delete("Patient", "${id}").statusIn("200,204");
    }

    private static JsonNode asserts(String json) throws IOException {
        JsonNode test = JSON.readTree(json).get("test").get(0);
        return JSON.createArrayNode().addAll(StreamSupport.stream(test.get("action").spliterator(), false)
                .filter(action -> action.has("assert")).map(action -> action.get("assert")).toList());
    }

    @Test
    void r4HasNoStopTestOnFailBecauseItHasNoSuchElement() throws IOException {
        for (JsonNode assertion : asserts(everyKindOfStep().toJson(FhirVersion.R4))) {
            assertThat(assertion.has("stopTestOnFail")).as(assertion.toString()).isFalse();
        }
    }

    @Test
    void r5RequiresStopTestOnFailOnEveryAssertion() throws IOException {
        JsonNode assertions = asserts(everyKindOfStep().toJson(FhirVersion.R5));

        assertThat(assertions).isNotEmpty();
        for (JsonNode assertion : assertions) {
            assertThat(assertion.get("stopTestOnFail").asBoolean(true)).as(assertion.toString()).isFalse();
        }
    }

    @Test
    void writingForR5DoesNotChangeWhatIsWrittenForR4Afterwards() throws IOException {
        LabScript script = everyKindOfStep();
        String r4 = script.toJson(FhirVersion.R4);

        script.toJson(FhirVersion.R5);

        assertThat(script.toJson(FhirVersion.R4)).isEqualTo(r4);
        assertThat(script.toJson()).isEqualTo(r4);
    }

    @ParameterizedTest
    @EnumSource(value = FhirVersion.class, names = {"R4", "R5"})
    void theTestScriptIsAnExactTestScriptOfTheVersionItIsWrittenFor(FhirVersion version) {
        ReadCheck check = FhirVersionRegistry.fromServiceLoader().get(version).orElseThrow()
                .check(Body.json(everyKindOfStep().toJson(version)));

        assertThat(check.errors()).isEmpty();
        assertThat(check.warnings()).isEmpty();
    }

    @Test
    void theR5TestScriptIsNotAnExactR4TestScript() {
        ReadCheck check = FhirVersionRegistry.fromServiceLoader().get(FhirVersion.R4).orElseThrow()
                .check(Body.json(everyKindOfStep().toJson(FhirVersion.R5)));

        assertThat(check.warnings()).anyMatch(warning -> warning.contains("stopTestOnFail"));
    }

    @Test
    void theFileNameCarriesTheVersion(@TempDir Path suite) throws IOException {
        Path r5 = everyKindOfStep().writeTo(suite, FhirVersion.R5);
        Path r4 = everyKindOfStep().writeTo(suite, FhirVersion.R4);

        assertThat(r5).hasFileName("TestScript-every-step-r5.json").exists();
        assertThat(r4).hasFileName("TestScript-every-step-r4.json").exists();
        assertThat(Files.readString(r5)).contains("stopTestOnFail");
        assertThat(Files.readString(r4)).doesNotContain("stopTestOnFail");
    }

    @Test
    void otherVersionsAreRefused() {
        assertThatThrownBy(() -> everyKindOfStep().toJson(FhirVersion.R6)).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("R4 and R5");
    }
}
