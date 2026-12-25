package at.hl7.testing.runner.core.evaluate;

import at.hl7.testing.runner.core.model.Body;
import at.hl7.testing.runner.core.model.FhirTemporal;
import at.hl7.testing.runner.core.spi.FhirPathEvaluator;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.Collections;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * What an expression or path makes of a body, with a FHIRPath engine that gives what a version's engine gives
 * (typed values, or the exception of an invalid expression); the real engines are tested in the version modules.
 */
class ExpressionEvaluatorTest {

    static final Body PATIENT = Body.json("""
            {"resourceType":"Patient","id":"p1","active":true,"name":[{"family":"Bucher"},{"family":"Mayer"}]}""");
    static final Body PATIENT_XML = Body.xml("""
            <Patient xmlns="http://hl7.org/fhir"><id value="p1"/><name><family value="Bucher"/></name></Patient>""");

    private List<Object> answer = List.of();
    private RuntimeException failure;
    final ExpressionEvaluator evaluator = new ExpressionEvaluator((FhirPathEvaluator) (body, expression) -> {
        if (failure != null) {
            throw failure;
        }
        return answer;
    });

    @Test
    void fhirPathValuesKeepTheirTypes() {
        answer = List.of(true, new BigDecimal("1.50"), 3, FhirTemporal.parse("2026-01-01").orElseThrow(),
                FhirTemporal.parse("2026-01-01T10:00:00+01:00").orElseThrow(), FhirTemporal.parse("10:30").orElseThrow(),
                "Bucher", "{\"family\":\"Bucher\"}");

        Evaluation evaluation = evaluator.evaluate(EvaluationKind.FHIRPATH, PATIENT, "Patient.x");

        assertThat(evaluation.succeeded()).isTrue();
        assertThat(evaluation.kind()).isEqualTo(EvaluationKind.FHIRPATH);
        assertThat(evaluation.expression()).isEqualTo("Patient.x");
        assertThat(evaluation.values()).containsExactly(
                new EvaluatedValue("boolean", "true"), new EvaluatedValue("decimal", "1.50"),
                new EvaluatedValue("integer", "3"), new EvaluatedValue("date", "2026-01-01"),
                new EvaluatedValue("dateTime", "2026-01-01T10:00:00+01:00"), new EvaluatedValue("time", "10:30"),
                new EvaluatedValue("string", "Bucher"), new EvaluatedValue("element", "{\"family\":\"Bucher\"}"));
    }

    @Test
    void anElementWithoutAValueThatTheEngineReportsAsNullIsTheTextNull() {
        answer = Collections.singletonList(null);

        Evaluation evaluation = evaluator.evaluate(EvaluationKind.FHIRPATH, PATIENT, "Patient.text.div");

        // what an assertion sees of the narrative in R5 (found by the server lab), not an exception
        assertThat(evaluation.succeeded()).isTrue();
        assertThat(evaluation.values()).containsExactly(new EvaluatedValue("string", "null"));
    }

    @Test
    void nothingFoundIsAResultNotAnError() {
        Evaluation evaluation = evaluator.evaluate(EvaluationKind.FHIRPATH, PATIENT, "Patient.gender");

        assertThat(evaluation.succeeded()).isTrue();
        assertThat(evaluation.values()).isEmpty();
        assertThat(evaluation.error()).isNull();
    }

    @Test
    void anExpressionTheEngineRejectsIsTheReasonNotAnException() {
        failure = new IllegalArgumentException("FHIRPath 'Patient.name.ofType(HumanName)': The name ofType is not a"
                + " valid function name");

        Evaluation evaluation = evaluator.evaluate(EvaluationKind.FHIRPATH, PATIENT, "Patient.name.ofType(HumanName)");

        assertThat(evaluation.succeeded()).isFalse();
        assertThat(evaluation.values()).isEmpty();
        assertThat(evaluation.error()).startsWith("Expression 'Patient.name.ofType(HumanName)' cannot be evaluated: ")
                .contains("ofType is not a valid function name");
    }

    @Test
    void anEmptyBodyCannotBeEvaluatedOnWhateverTheKind() {
        Body empty = Body.of(new byte[0], "application/fhir+json");

        assertThat(evaluator.evaluate(EvaluationKind.FHIRPATH, empty, "Patient.id").error())
                .isEqualTo("The body is empty, expression 'Patient.id' cannot be evaluated");
        assertThat(evaluator.evaluate(EvaluationKind.JSONPATH, empty, "$.id").error())
                .isEqualTo("The body is empty, JSONPath '$.id' cannot be evaluated");
        assertThat(evaluator.evaluate(EvaluationKind.XPATH, empty, "/Patient").error())
                .isEqualTo("The body is empty, XPath '/Patient' cannot be evaluated");
    }

    @Test
    void jsonPathFindsTextAndSaysWhenTheBodyIsNotJson() {
        assertThat(evaluator.evaluate(EvaluationKind.JSONPATH, PATIENT, "$.name[*].family").values())
                .containsExactly(new EvaluatedValue("text", "Bucher"), new EvaluatedValue("text", "Mayer"));
        assertThat(evaluator.evaluate(EvaluationKind.JSONPATH, PATIENT, "$.gender").values()).isEmpty();

        Evaluation onXml = evaluator.evaluate(EvaluationKind.JSONPATH, PATIENT_XML, "$.id");

        assertThat(onXml.succeeded()).isFalse();
        assertThat(onXml.error()).isEqualTo("A JSONPath can only be evaluated on JSON content, but the body is XML");
    }

    @Test
    void xPathFindsTextWithoutNamespacesAndSaysWhenTheBodyIsNotXml() {
        assertThat(evaluator.evaluate(EvaluationKind.XPATH, PATIENT_XML, "/Patient/name/family/@value").values())
                .containsExactly(new EvaluatedValue("text", "Bucher"));
        assertThat(evaluator.evaluate(EvaluationKind.XPATH, PATIENT_XML, "/Patient/id").values())
                .as("an element with a value attribute evaluates to it").containsExactly(new EvaluatedValue("text", "p1"));

        Evaluation onJson = evaluator.evaluate(EvaluationKind.XPATH, PATIENT, "/Patient/id");

        assertThat(onJson.error()).isEqualTo("An XPath can only be evaluated on XML content, but the body is JSON");
    }

    @Test
    void anInvalidPathIsTheReason() {
        assertThat(evaluator.evaluate(EvaluationKind.JSONPATH, PATIENT, "$..[").error()).contains("is no valid JSONPath");
        assertThat(evaluator.evaluate(EvaluationKind.XPATH, PATIENT_XML, "/Patient/[").error())
                .contains("is no valid XPath");
    }

    @Test
    void aBodyThatIsNeitherJsonNorXmlIsSaidSo() {
        Body text = Body.of("plain", "text/plain");

        assertThat(evaluator.evaluate(EvaluationKind.JSONPATH, text, "$.id").error())
                .isEqualTo("A JSONPath can only be evaluated on JSON content, but the body is neither JSON nor XML");
    }
}
