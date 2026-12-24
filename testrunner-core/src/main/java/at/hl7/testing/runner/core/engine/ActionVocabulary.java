package at.hl7.testing.runner.core.engine;

import at.hl7.testing.runner.core.model.Assertion;
import at.hl7.testing.runner.core.model.Check;
import at.hl7.testing.runner.core.model.HttpMethod;
import at.hl7.testing.runner.core.model.OperationType;
import at.hl7.testing.runner.core.model.Operator;
import jakarta.annotation.Nonnull;
import jakarta.annotation.Nullable;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * What the runner understands of an operation and of an assertion, as data: the kinds of check an assertion can have with the
 * operators each allows, and the types of operation with what each needs. It is the rules of {@code ActionRules} read out, so a
 * tool that helps write a TestScript – the workbench's structured editor – offers what the runner accepts and nothing a run
 * would refuse, without a copy of the rules that could drift (ADR-0028 P4).
 */
public final class ActionVocabulary {

    private ActionVocabulary() {
    }

    /**
     * One kind of check: the element of {@code assert} that says what is checked.
     *
     * @param name              the element, e.g. {@code responseCode}
     * @param operators         the operators it can be used with, the first being the default; empty if it ignores the operator
     *                          ({@code validateProfileId}) or the runner cannot evaluate it. {@code manualEval} is not among them:
     *                          it needs a human
     * @param defaultOperator   the operator a check uses when the assertion names none
     * @param comparesWithValue whether the assertion needs {@code value} or {@code compareToSourceId} to compare with (headers,
     *                          paths and expressions); the others carry what they expect in their own element
     * @param supported         whether the runner can evaluate it; {@code requestMethod} and {@code requestURL} cannot
     * @param unsupportedReason why not, {@code null} if it can
     */
    public record CheckKind(@Nonnull String name, @Nonnull List<Operator> operators, @Nonnull Operator defaultOperator,
                            boolean comparesWithValue, boolean supported, @Nullable String unsupportedReason) {

        public CheckKind {
            operators = List.copyOf(operators);
        }
    }

    /**
     * One type of operation.
     *
     * @param code              the code written in a TestScript, e.g. {@code read}
     * @param type              the type
     * @param defaultMethod     the HTTP method a request of this type uses, {@code null} if it names none
     * @param needsSource       whether an operation with this type's method sends a body and so needs a {@code sourceId}
     * @param needsResource     whether {@code params} need a resource type to build {@code [base]/[type][params]}
     * @param fixedUrl          whether the URL needs no resource type: {@code [base]} or {@code [base]/metadata}
     * @param allowsTargetId    whether the operation may name a {@code targetId}
     * @param allowsParams      whether the operation may have {@code params}
     */
    public record OperationKind(@Nonnull String code, @Nonnull OperationType type, @Nullable HttpMethod defaultMethod,
                                boolean needsSource, boolean needsResource, boolean fixedUrl, boolean allowsTargetId,
                                boolean allowsParams) {
    }

    /** The kinds of check, in the order of the specification's elements. */
    @Nonnull
    public static List<CheckKind> checks() {
        return List.of(
                kind(new Check.ContentType("application/fhir+json")),
                kind(new Check.Expression("id")),
                kind(new Check.HeaderField("Content-Type")),
                kind(new Check.MinimumId("fixture")),
                kind(new Check.NavigationLinks(true)),
                kind(new Check.Path("$.id")),
                kind(new Check.RequestMethod("get")),
                kind(new Check.RequestUrl("/")),
                kind(new Check.Resource("Patient")),
                kind(new Check.Response("okay", 200)),
                kind(new Check.ResponseCode("200")),
                kind(new Check.ValidateProfile("profile")));
    }

    /** The types of operation the runner knows, with the code of each; an operation of another code needs a method and an address. */
    @Nonnull
    public static List<OperationKind> operations() {
        return Arrays.stream(OperationType.values()).filter(type -> type != OperationType.OTHER).map(type -> {
            HttpMethod method = type.defaultMethod().orElse(null);
            return new OperationKind(type.name().toLowerCase(Locale.ROOT), type, method,
                    method != null && method.sendsBody() && !ActionRules.sendsWithoutSource(type),
                    ActionRules.needsResource(type), ActionRules.fixedUrl(type),
                    type != OperationType.SEARCH && type != OperationType.CREATE,
                    type != OperationType.CREATE && type != OperationType.TRANSACTION && type != OperationType.BATCH);
        }).toList();
    }

    private static CheckKind kind(Check check) {
        List<Operator> allowed = ActionRules.allowedOperators(check).stream().filter(o -> o != Operator.MANUAL_EVAL).toList();
        Operator defaultOperator = ActionRules.defaultOperator(check);
        List<Operator> operators = allowed.stream().sorted((a, b) -> Boolean.compare(b == defaultOperator, a == defaultOperator))
                .toList();
        String reason = ActionRules.unsupported(Assertion.builder(check).build());
        return new CheckKind(ActionRules.checkName(check), reason == null ? operators : List.of(), defaultOperator,
                ActionRules.comparesWithValue(check), reason == null, reason);
    }
}
