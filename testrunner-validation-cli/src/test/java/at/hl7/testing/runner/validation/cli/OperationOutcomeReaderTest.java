package at.hl7.testing.runner.validation.cli;

import at.hl7.testing.runner.core.spi.ValidationResult;
import at.hl7.testing.runner.core.spi.ValidatorUnavailableException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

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

    @Test
    void allOkIsValidWithoutAnIssue() {
        ValidationResult result = OperationOutcomeReader.read("""
                {"resourceType":"OperationOutcome","issue":[
                  {"severity":"information","code":"informational","details":{"text":"All OK"}}]}""");

        assertThat(result.isValid()).isTrue();
        assertThat(result.issues()).isEmpty();
    }

    /** The validator says "All OK" when it found nothing; an answer that says nothing proves no validation. */
    @ParameterizedTest
    @ValueSource(strings = {
            "{\"resourceType\":\"OperationOutcome\"}",
            "{\"resourceType\":\"OperationOutcome\",\"issue\":[]}",
            "{\"resourceType\":\"Bundle\"}",
            "{\"resourceType\":\"Bundle\",\"entry\":[]}",
            "{\"resourceType\":\"Bundle\",\"entry\":[{\"resource\":{\"resourceType\":\"OperationOutcome\"}}]}"})
    void anAnswerWithoutIssuesIsNotValidated(String answer) {
        assertThatThrownBy(() -> OperationOutcomeReader.read(answer))
                .isInstanceOf(ValidatorUnavailableException.class)
                .hasMessageContaining("no issues, not even \"All OK\"")
                .hasMessageContaining("nothing shows that it validated");
    }

    @Test
    void aBundleEntryThatIsNoOperationOutcomeIsNotValidated() {
        assertThatThrownBy(() -> OperationOutcomeReader.read("""
                {"resourceType":"Bundle","entry":[
                  {"resource":{"resourceType":"Patient","issue":[{"severity":"information"}]}}]}"""))
                .isInstanceOf(ValidatorUnavailableException.class)
                .hasMessage("The FHIR validator wrote no OperationOutcome but a Patient");
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "\"severity\":\"\",", "\"severity\":\"severe\","})
    void anIssueWithoutAKnownSeverityIsNotValidatedAsItCouldBeAnError(String severity) {
        assertThatThrownBy(() -> OperationOutcomeReader.read("{\"resourceType\":\"OperationOutcome\",\"issue\":[{"
                + severity + "\"details\":{\"text\":\"boom\"}}]}"))
                .isInstanceOf(ValidatorUnavailableException.class)
                .hasMessageContaining("without a known severity")
                .hasMessageContaining("boom");
    }

    /** {@code success} is a severity since FHIR R5. */
    @Test
    void successIsNoError() {
        assertThat(OperationOutcomeReader.read("""
                {"resourceType":"OperationOutcome","issue":[{"severity":"success","details":{"text":"fine"}}]}""")
                .isValid()).isTrue();
    }
}
