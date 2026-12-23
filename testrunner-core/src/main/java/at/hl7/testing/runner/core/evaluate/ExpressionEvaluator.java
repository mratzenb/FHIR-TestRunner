package at.hl7.testing.runner.core.evaluate;

import at.hl7.testing.runner.core.content.PathEvaluator;
import at.hl7.testing.runner.core.model.Body;
import at.hl7.testing.runner.core.model.ContentFormat;
import at.hl7.testing.runner.core.model.FhirTemporal;
import at.hl7.testing.runner.core.spi.FhirPathEvaluator;
import jakarta.annotation.Nonnull;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/**
 * Evaluates an expression or a path on a body exactly as an assertion or a variable of a TestScript does, so that what
 * a person sees while writing one is what the run will make of it: FHIRPath by the engine of the FHIR version
 * ({@link FhirPathEvaluator}), JSONPath and XPath by {@link PathEvaluator}. Nothing is reimplemented here.
 *
 * <p>An expression that cannot be evaluated is not an exception but the {@link Evaluation#error() reason} in the
 * result: it is what the person is looking for. Thread-safe if the {@link FhirPathEvaluator} is.
 */
public final class ExpressionEvaluator {

    private final FhirPathEvaluator fhirPath;

    /** @param fhirPath the FHIRPath engine of the FHIR version of the resources, see {@code FhirVersionSupport.fhirPath()} */
    public ExpressionEvaluator(@Nonnull FhirPathEvaluator fhirPath) {
        this.fhirPath = fhirPath;
    }

    /**
     * Evaluates {@code expression} on {@code body}.
     *
     * <p>A JSONPath needs a JSON body and an XPath an XML body; with an assertion that has a {@code path} the format of
     * the body alone decides which of them it is, here the person says which one they mean, and a body of the other
     * format is reported instead of silently finding nothing.
     */
    @Nonnull
    public Evaluation evaluate(@Nonnull EvaluationKind kind, @Nonnull Body body, @Nonnull String expression) {
        if (body.isEmpty()) {
            return failed(kind, expression, "The body is empty, " + describe(kind) + " '" + expression
                    + "' cannot be evaluated");
        }
        return switch (kind) {
            case FHIRPATH -> fhirPath(body, expression);
            case JSONPATH -> path(kind, ContentFormat.JSON, body, expression);
            case XPATH -> path(kind, ContentFormat.XML, body, expression);
        };
    }

    private Evaluation fhirPath(Body body, String expression) {
        List<Object> found;
        try {
            found = fhirPath.evaluate(body, expression);
        } catch (IllegalArgumentException e) {
            return failed(EvaluationKind.FHIRPATH, expression, "Expression '" + expression + "' cannot be evaluated: "
                    + e.getMessage());
        }
        List<EvaluatedValue> values = new ArrayList<>(found.size());
        for (Object value : found) {
            values.add(typed(value));
        }
        return new Evaluation(EvaluationKind.FHIRPATH, expression, values, null);
    }

    private static Evaluation path(EvaluationKind kind, ContentFormat needed, Body body, String expression) {
        if (body.format() != needed) {
            return failed(kind, expression, (kind == EvaluationKind.XPATH ? "An " : "A ") + describe(kind)
                    + " can only be evaluated on " + needed.name() + " content, but the body is "
                    + (body.format() == ContentFormat.OTHER ? "neither JSON nor XML" : body.format().name()));
        }
        List<String> found;
        try {
            found = PathEvaluator.evaluate(body, expression);
        } catch (IllegalArgumentException e) {
            return failed(kind, expression, e.getMessage());
        }
        return new Evaluation(kind, expression, found.stream().map(text -> new EvaluatedValue("text", text)).toList(),
                null);
    }

    /**
     * The type of a FHIRPath result as {@link FhirPathEvaluator#evaluate} gives it. An element without a value that the
     * engine reports as {@code null} – the narrative {@code Patient.text.div} of R5 – is the text {@code null}, which is
     * what an assertion sees (the server lab found it).
     */
    private static EvaluatedValue typed(Object value) {
        return switch (value) {
            case null -> new EvaluatedValue("string", "null");
            case Boolean b -> new EvaluatedValue("boolean", b.toString());
            case BigDecimal d -> new EvaluatedValue("decimal", d.toPlainString());
            case Number n -> new EvaluatedValue("integer", n.toString());
            case FhirTemporal t -> new EvaluatedValue(temporalType(t.text()), t.text());
            default -> {
                String text = String.valueOf(value);
                yield new EvaluatedValue(text.startsWith("{") ? "element" : "string", text);
            }
        };
    }

    /** {@code time} has no date part, {@code dateTime} has a time part (an {@code instant} is a {@code dateTime}). */
    private static String temporalType(String text) {
        if (text.length() >= 3 && text.charAt(2) == ':') {
            return "time";
        }
        return text.indexOf('T') >= 0 ? "dateTime" : "date";
    }

    private static String describe(EvaluationKind kind) {
        return switch (kind) {
            case FHIRPATH -> "expression";
            case JSONPATH -> "JSONPath";
            case XPATH -> "XPath";
        };
    }

    private static Evaluation failed(EvaluationKind kind, String expression, String error) {
        return new Evaluation(kind, expression, List.of(), error);
    }
}
