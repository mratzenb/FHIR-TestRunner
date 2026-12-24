package at.hl7.testing.runner.core.engine;

import at.hl7.testing.runner.core.model.Assertion;
import at.hl7.testing.runner.core.model.Check;
import at.hl7.testing.runner.core.model.HttpMethod;
import at.hl7.testing.runner.core.model.Operation;
import at.hl7.testing.runner.core.model.OperationType;
import at.hl7.testing.runner.core.model.Operator;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The vocabulary of operations and assertions as data ({@link ActionVocabulary}, ADR-0028 P4) is the rules of {@code ActionRules}
 * read out: what it offers is accepted, what it leaves out is refused – checked against the rules themselves, so that a rule that
 * changes cannot leave a tool offering what a run would refuse.
 */
class ActionVocabularyTest {

    @Test
    void theChecksAreThoseOfTheSpecificationInItsOrder() {
        assertThat(ActionVocabulary.checks()).extracting(ActionVocabulary.CheckKind::name).containsExactly("contentType",
                "expression", "headerField", "minimumId", "navigationLinks", "path", "requestMethod", "requestURL", "resource",
                "response", "responseCode", "validateProfileId");
    }

    @Test
    void theDefaultOperatorComesFirstAndManualEvalIsNeverOffered() {
        for (ActionVocabulary.CheckKind kind : ActionVocabulary.checks()) {
            assertThat(kind.operators()).as(kind.name()).doesNotContain(Operator.MANUAL_EVAL);
            if (!kind.operators().isEmpty()) {
                assertThat(kind.operators().getFirst()).as(kind.name() + " starts with its default").isEqualTo(kind.defaultOperator());
            }
        }
        assertThat(kind("expression").operators()).first().isEqualTo(Operator.EVAL);
        assertThat(kind("responseCode").operators()).contains(Operator.IN, Operator.NOT_IN).first().isEqualTo(Operator.EQUALS);
        assertThat(kind("contentType").defaultOperator()).isEqualTo(Operator.CONTAINS);
    }

    @Test
    void aCheckTheRunnerCannotEvaluateOrThatIgnoresTheOperatorOffersNoOperatorAndSaysWhy() {
        assertThat(kind("validateProfileId").operators()).isEmpty();
        assertThat(kind("validateProfileId").supported()).isTrue();
        assertThat(kind("requestMethod").supported()).isFalse();
        assertThat(kind("requestMethod").unsupportedReason()).contains("not supported");
        assertThat(kind("requestURL").supported()).isFalse();
        assertThat(kind("responseCode").unsupportedReason()).isNull();
    }

    @Test
    void whatIsOfferedIsAcceptedAndWhatIsLeftOutIsRefusedByTheRulesThemselves() {
        for (ActionVocabulary.CheckKind kind : ActionVocabulary.checks()) {
            if (!kind.supported() || kind.operators().isEmpty()) {
                continue;
            }
            Check check = sample(kind.name());
            for (Operator operator : Operator.values()) {
                if (operator == Operator.MANUAL_EVAL) {
                    continue;
                }
                Assertion assertion = Assertion.builder(check).operator(operator).value("x").build();
                if (kind.operators().contains(operator)) {
                    assertThat(ActionRules.problems(assertion)).as(kind.name() + " with " + operator.code()).isEmpty();
                } else {
                    assertThat(ActionRules.problems(assertion)).as(kind.name() + " with " + operator.code())
                            .anyMatch(p -> p.contains("cannot be used with"));
                }
            }
        }
    }

    @Test
    void aCheckThatComparesWithAValueNeedsOneUnlessItsOperatorDoesNot() {
        assertThat(ActionVocabulary.checks()).filteredOn(ActionVocabulary.CheckKind::comparesWithValue)
                .extracting(ActionVocabulary.CheckKind::name).containsExactly("expression", "headerField", "path");
        assertThat(ActionRules.problems(Assertion.builder(new Check.HeaderField("ETag")).operator(Operator.EQUALS).build()))
                .anyMatch(p -> p.contains("needs a value or compareToSourceId"));
    }

    @Test
    void everyTypeOfOperationButOtherIsOfferedWithWhatItNeeds() {
        List<ActionVocabulary.OperationKind> operations = ActionVocabulary.operations();

        assertThat(operations).extracting(ActionVocabulary.OperationKind::type).doesNotContain(OperationType.OTHER)
                .containsExactlyInAnyOrderElementsOf(Arrays.stream(OperationType.values()).filter(t -> t != OperationType.OTHER)
                        .toList());
        assertThat(operations).allSatisfy(op -> assertThat(OperationType.fromCode(op.code())).as(op.code()).isEqualTo(op.type()));
        assertThat(operation("read").defaultMethod()).isEqualTo(HttpMethod.GET);
        assertThat(operation("read").needsSource()).isFalse();
        assertThat(operation("read").needsResource()).isTrue();
        assertThat(operation("create").needsSource()).isTrue();
        assertThat(operation("create").allowsTargetId()).isFalse();
        assertThat(operation("create").allowsParams()).isFalse();
        assertThat(operation("search").needsSource()).as("a search sends its parameters in the URL").isFalse();
        assertThat(operation("search").allowsTargetId()).isFalse();
        assertThat(operation("capabilities").fixedUrl()).isTrue();
        assertThat(operation("transaction").allowsParams()).isFalse();
    }

    @Test
    void whatTheVocabularySaysAnOperationNeedsIsWhatTheRulesRequire() {
        for (ActionVocabulary.OperationKind kind : ActionVocabulary.operations()) {
            Operation noSource = Operation.builder().type(kind.code()).resource("Patient").build();
            assertThat(ActionRules.problems(noSource).stream().anyMatch(p -> p.contains("nothing to send")))
                    .as(kind.code() + " without sourceId").isEqualTo(kind.needsSource());
            Operation withTarget = Operation.builder().type(kind.code()).resource("Patient").targetId("x").sourceId("y").build();
            assertThat(ActionRules.problems(withTarget).stream().anyMatch(p -> p.contains("must not have a targetId")))
                    .as(kind.code() + " with targetId").isEqualTo(!kind.allowsTargetId());
            Operation withParams = Operation.builder().type(kind.code()).resource("Patient").params("/1").sourceId("y").build();
            assertThat(ActionRules.problems(withParams).stream().anyMatch(p -> p.contains("must not have params")))
                    .as(kind.code() + " with params").isEqualTo(!kind.allowsParams());
        }
    }

    private static ActionVocabulary.CheckKind kind(String name) {
        return ActionVocabulary.checks().stream().filter(k -> k.name().equals(name)).findFirst().orElseThrow();
    }

    private static ActionVocabulary.OperationKind operation(String code) {
        return ActionVocabulary.operations().stream().filter(o -> o.code().equals(code)).findFirst().orElseThrow();
    }

    private static Check sample(String name) {
        return switch (name) {
            case "contentType" -> new Check.ContentType("application/fhir+json");
            case "expression" -> new Check.Expression("id");
            case "headerField" -> new Check.HeaderField("ETag");
            case "minimumId" -> new Check.MinimumId("f");
            case "navigationLinks" -> new Check.NavigationLinks(true);
            case "path" -> new Check.Path("$.id");
            case "resource" -> new Check.Resource("Patient");
            case "response" -> new Check.Response("okay", 200);
            case "responseCode" -> new Check.ResponseCode("200");
            default -> throw new IllegalArgumentException(name);
        };
    }
}
