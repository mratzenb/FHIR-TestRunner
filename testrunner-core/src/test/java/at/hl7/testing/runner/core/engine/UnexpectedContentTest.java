package at.hl7.testing.runner.core.engine;

import at.hl7.testing.runner.core.model.Assertion;
import at.hl7.testing.runner.core.model.Check;
import at.hl7.testing.runner.core.model.Operation;
import at.hl7.testing.runner.core.model.Operator;
import at.hl7.testing.runner.core.model.TestDefinition;
import at.hl7.testing.runner.core.model.VariableDefinition;
import at.hl7.testing.runner.core.report.ActionResult;
import at.hl7.testing.runner.core.report.Outcome;
import at.hl7.testing.runner.core.report.PhaseKind;
import at.hl7.testing.runner.core.report.PhaseResult;
import at.hl7.testing.runner.core.report.TestScriptResult;
import at.hl7.testing.runner.core.spi.ProfileValidator;
import at.hl7.testing.runner.core.spi.ValidationRequest;
import at.hl7.testing.runner.core.spi.ValidationResult;
import at.hl7.testing.runner.testsupport.InMemoryFhirServer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import static at.hl7.testing.runner.core.engine.Scripts.check;
import static at.hl7.testing.runner.core.engine.Scripts.op;
import static at.hl7.testing.runner.core.engine.Scripts.responseCode;
import static at.hl7.testing.runner.core.engine.Scripts.script;
import static at.hl7.testing.runner.core.engine.Scripts.test;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Whatever an action meets – content nobody expected, or a bug – is an {@code error} of that action: the other results
 * stay, and the teardown and the autodelete run, so nothing is left on the server.
 */
class UnexpectedContentTest extends EngineTestBase {

    private static final String NO_GENDER = """
            {"resourceType":"Patient","id":"pat-1"}""";
    private static final String GENDER = """
            {"resourceType":"Patient","id":"ok","gender":"male"}""";

    @BeforeEach
    void answers() {
        server.on("GET", "/Patient/broken", InMemoryFhirServer.Answer.json(200, "{\"resourceType\":\"Patient\", <html>"));
        server.on("GET", "/Patient/ok", InMemoryFhirServer.Answer.json(200, GENDER));
        harness.resource("created", NO_GENDER);
    }

    @Test
    void pathOnAResponseThatIsNoValidJson() {
        assertErrorAndCleanUp(run(test("t", read("broken", null), check(new Check.Path("$.gender"), Operator.EQUALS, "male"))),
                "the content is no valid JSON");
    }

    @Test
    void variableWithAPathOnAResponseThatIsNoValidJson() {
        harness.add("ts", script().fixture("created", true, true)
                .variable(new VariableDefinition("v", null, null, "$.id", null, "kept", null))
                .test(test("t", read("broken", "kept"), read("${v}", null)))
                .build());

        assertErrorAndCleanUp(harness.runOne(), "the content is no valid JSON");
    }

    @Test
    void targetIdNamingAResponseThatIsNoValidJson() {
        assertErrorAndCleanUp(run(test("t", read("broken", "kept"), op("read", null, null, "kept", null, null))),
                "the response of targetId 'kept' cannot be read: Invalid JSON");
    }

    @Test
    void sourceIdNamingAResponseThatIsNoValidJson() {
        assertErrorAndCleanUp(run(test("t", read("broken", "kept"), op("create", null, "kept", null, null, null))),
                "the content of sourceId 'kept' cannot be read: Invalid JSON");
    }

    @ParameterizedTest
    @EnumSource(value = Operator.class, mode = EnumSource.Mode.EXCLUDE, names = {"EMPTY", "NOT_EMPTY", "EVAL", "MANUAL_EVAL"})
    void comparingWithAnExpressionThatFindsNothingIsAnErrorForEveryOperator(Operator operator) {
        Assertion assertion = check(new Check.Expression("Patient.gender")).toBuilder().operator(operator)
                .compareToSourceId("created").compareToSourceExpression("Patient.gender").build();

        assertErrorAndCleanUp(run(test("t", read("ok", null), assertion)), "compareToSourceExpression 'Patient.gender'"
                + " found nothing on fixture 'created', so there is no value to compare with");
    }

    @Test
    void comparingWithAPathThatFindsNothingIsAnErrorAlsoIfTheActualValueIsMissing() {
        Assertion assertion = check(new Check.Path("$.birthDate")).toBuilder().operator(Operator.EQUALS)
                .compareToSourceId("created").compareToSourcePath("$.birthDate").build();

        assertErrorAndCleanUp(run(test("t", read("ok", null), assertion)), "compareToSourcePath '$.birthDate' found"
                + " nothing on fixture 'created'");
    }

    @Test
    void emptyNeedsNoValueToCompareWith() {
        Assertion assertion = check(new Check.Path("$.birthDate")).toBuilder().operator(Operator.EMPTY)
                .compareToSourceId("created").compareToSourcePath("$.birthDate").build();

        assertThat(run(test("t", read("ok", null), assertion)).outcome()).isEqualTo(Outcome.PASS);
    }

    /** The safety net: a bug in a component an action uses, here the validator. */
    @Test
    void anUnexpectedExceptionIsAnErrorOfItsActionAndTheNextTestStillRuns() {
        harness.validator(new ProfileValidator() {
            @Override
            public boolean isEnabled() {
                return true;
            }

            @Override
            public String description() {
                return "a validator with a bug";
            }

            @Override
            public ValidationResult validate(ValidationRequest request) {
                throw new IllegalStateException("a bug");
            }
        }).add("ts", script().fixture("created", true, true).profile("p", "http://example.org/P")
                .test(test("t", read("ok", null), responseCode("200"), check(new Check.ValidateProfile("p")),
                        responseCode("200")))
                .test(test("next", read("ok", null), responseCode("200")))
                .build());

        TestScriptResult result = harness.runOne();

        assertErrorAndCleanUp(result, "Unexpected error: java.lang.IllegalStateException: a bug");
        assertThat(phase(result, "t").actions()).extracting(ActionResult::outcome)
                .containsExactly(Outcome.PASS, Outcome.PASS, Outcome.ERROR);
        assertThat(phase(result, "next").outcome()).isEqualTo(Outcome.PASS);
    }

    @Test
    void anUnexpectedExceptionWhileCreatingFixturesIsAnErrorOfTheSetupAndCreatedOnesAreDeleted() {
        harness.resource("odd", "{\"resourceType\":\"No Type\",\"id\":\"x\"}") // makes no URL
                .add("ts", script().fixture("created", true, true).fixture("odd", true, true)
                        .test(test("t", read("ok", null))).build());

        TestScriptResult result = harness.runOne();

        assertThat(phase(result, "Setup").outcome()).isEqualTo(Outcome.ERROR);
        assertThat(phase(result, "Setup").messages().getFirst()).startsWith("Fixture initialization failed: Unexpected error:");
        assertThat(phase(result, "t").outcome()).isEqualTo(Outcome.SKIP);
        assertThat(server.requestLines()).containsExactly("POST /Patient", "DELETE /Patient/1");
    }

    @Test
    void aFixtureThatCannotBeDeletedDoesNotKeepTheOthers() {
        server.on("POST", "/Organization", InMemoryFhirServer.Answer.json(201, "{\"resourceType\":\"Organization\",\"id\":\"a b\"}"));
        harness.resource("org", ORGANIZATION).add("ts", script().fixture("created", true, true).fixture("org", true, true)
                .test(test("t", read("ok", null))).build());

        TestScriptResult result = harness.runOne();

        assertThat(phase(result, "Teardown").outcome()).isEqualTo(Outcome.ERROR);
        assertThat(phase(result, "Teardown").messages()).singleElement().asString()
                .startsWith("Autodelete of fixture 'org' failed: Unexpected error:");
        assertThat(server.requestLines()).endsWith("DELETE /Patient/1");
    }

    private TestScriptResult run(TestDefinition test) {
        return harness.add("ts", script().fixture("created", true, true).test(test).build()).runOne();
    }

    private static Operation read(String id, String responseId) {
        return op("read", "Patient", null, null, "/" + id, responseId);
    }

    /** The test is an error with this message, every phase is reported and the created fixture is deleted. */
    private void assertErrorAndCleanUp(TestScriptResult result, String message) {
        assertThat(result.phases()).extracting(PhaseResult::kind)
                .startsWith(PhaseKind.SETUP, PhaseKind.TEST).endsWith(PhaseKind.TEARDOWN);
        assertThat(phase(result, "Setup").outcome()).isEqualTo(Outcome.PASS);
        assertThat(phase(result, "t").outcome()).isEqualTo(Outcome.ERROR);
        assertThat(phase(result, "t").messages()).singleElement().asString().contains(message);
        assertThat(phase(result, "Teardown").outcome()).isEqualTo(Outcome.PASS);
        assertThat(server.requestLines()).contains("POST /Patient").endsWith("DELETE /Patient/1");
    }
}
