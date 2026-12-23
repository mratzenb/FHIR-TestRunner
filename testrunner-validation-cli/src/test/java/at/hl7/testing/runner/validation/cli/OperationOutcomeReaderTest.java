package at.hl7.testing.runner.validation.cli;

import at.hl7.testing.runner.core.spi.ValidationResult;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** The OperationOutcome of the validator, read into issues – with the line and column it placed them at (ADR-0035). */
class OperationOutcomeReaderTest {

    @Test
    void readsTheLineAndColumnOfAnIssueWhereTheValidatorSaidThem() {
        ValidationResult result = OperationOutcomeReader.read("""
                {"resourceType":"OperationOutcome","issue":[
                  {"severity":"error","code":"structure","details":{"text":"Patient.name: minimum required = 1"},
                   "expression":["Patient"],
                   "extension":[
                     {"url":"http://hl7.org/fhir/StructureDefinition/operationoutcome-issue-line","valueInteger":12},
                     {"url":"http://hl7.org/fhir/StructureDefinition/operationoutcome-issue-col","valueInteger":5}]},
                  {"severity":"warning","code":"informational","details":{"text":"no position"}}]}""");

        assertThat(result.issues()).satisfiesExactly(placed -> {
            assertThat(placed.location()).isEqualTo("Patient");
            assertThat(placed.line()).isEqualTo(12);
            assertThat(placed.col()).isEqualTo(5);
        }, unplaced -> {
            assertThat(unplaced.line()).isNull();
            assertThat(unplaced.col()).isNull();
        });
    }

    @Test
    void aPositionThatIsNotPositiveIsNoPosition() {
        ValidationResult result = OperationOutcomeReader.read("""
                {"resourceType":"OperationOutcome","issue":[
                  {"severity":"error","details":{"text":"x"},
                   "extension":[{"url":"http://hl7.org/fhir/StructureDefinition/operationoutcome-issue-line","valueInteger":0}]}]}""");

        assertThat(result.issues().getFirst().line()).isNull();
    }
}
