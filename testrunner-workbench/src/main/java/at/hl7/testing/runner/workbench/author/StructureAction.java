package at.hl7.testing.runner.workbench.author;

import jakarta.annotation.Nonnull;
import jakarta.annotation.Nullable;

import java.util.List;

/**
 * An operation or an assertion.
 *
 * @param path    {@code test[1].action[2]}
 * @param kind    {@code operation} or {@code assert}
 * @param summary what it does, in a line
 * @param fields  the elements it has that the form edits, in the order of the specification
 * @param others  the elements it has that the form does not edit: change them in the text
 */
public record StructureAction(@Nonnull String path, @Nonnull String kind, @Nonnull String summary, @Nonnull List<StructureField> fields,
                     @Nonnull List<String> others) {

    public StructureAction {
        fields = List.copyOf(fields);
        others = List.copyOf(others);
    }
}
