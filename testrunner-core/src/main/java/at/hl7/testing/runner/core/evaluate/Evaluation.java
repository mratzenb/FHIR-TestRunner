package at.hl7.testing.runner.core.evaluate;

import jakarta.annotation.Nonnull;
import jakarta.annotation.Nullable;

import java.util.List;

/**
 * What an expression or path made of a body: the values it found – none is a result too, and the one an assertion
 * treats as {@code empty} – or the reason it cannot be evaluated.
 *
 * @param kind       the language of {@code expression}
 * @param expression the expression as given
 * @param values     what it found, in order; empty if it found nothing or {@code error} is set
 * @param error      why it cannot be evaluated, {@code null} if it could: no valid expression, no body, a body of the
 *                   wrong format, a function the engine of that FHIR version rejects
 */
public record Evaluation(@Nonnull EvaluationKind kind, @Nonnull String expression, @Nonnull List<EvaluatedValue> values,
                         @Nullable String error) {

    public Evaluation {
        values = List.copyOf(values);
    }

    /** Whether the expression could be evaluated; it may still have found nothing. */
    public boolean succeeded() {
        return error == null;
    }
}
