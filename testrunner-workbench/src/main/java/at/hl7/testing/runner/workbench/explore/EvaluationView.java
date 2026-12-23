package at.hl7.testing.runner.workbench.explore;

import jakarta.annotation.Nonnull;
import jakarta.annotation.Nullable;

import java.util.List;

/**
 * What an expression made of a body: the values – none is a result too, which an {@code empty} assertion treats as such –
 * or the reason it cannot be evaluated.
 *
 * @param kind       {@code fhirpath}, {@code jsonpath} or {@code xpath}
 * @param expression the expression as given
 * @param version    the FHIR version of the engine that evaluated it
 * @param values     what it found, in order, cut at a limit
 * @param totalCount how many values it found
 * @param truncated  whether {@code values} is cut
 * @param error      why it cannot be evaluated; none if it could
 * @param notes      what is known about this expression in this version
 */
public record EvaluationView(@Nonnull String kind, @Nonnull String expression, @Nonnull String version,
                             @Nonnull List<ValueView> values, int totalCount, boolean truncated,
                             @Nullable String error, @Nonnull List<NoteView> notes) {

    public EvaluationView {
        values = List.copyOf(values);
        notes = List.copyOf(notes);
    }
}
