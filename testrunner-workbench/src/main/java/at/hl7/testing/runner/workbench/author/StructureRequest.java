package at.hl7.testing.runner.workbench.author;

import jakarta.annotation.Nonnull;
import jakarta.annotation.Nullable;

import java.util.List;

/**
 * A TestScript text to describe, and the edits to make to it first (ADR-0034, ADR-0028 P4).
 *
 * @param text  the TestScript, JSON
 * @param edits the edits, applied in this order as a whole – one that cannot be made refuses all; none to only describe the text
 */
public record StructureRequest(@Nonnull String text, @Nonnull List<StructureEdit> edits) {

    public StructureRequest(@Nonnull String text, @Nullable List<StructureEdit> edits) {
        this.text = text;
        this.edits = edits == null ? List.of() : List.copyOf(edits);
    }
}
