package at.hl7.testing.runner.workbench.explore;

import jakarta.annotation.Nonnull;

/**
 * Something known about how an expression behaves that one would not expect, shown next to it (ADR-0033). The notes are
 * data of the workbench, each with the test that pins it; they are not an evaluator.
 *
 * @param id       the id of the note
 * @param text     what to know
 * @param pinnedBy the test that pins it, e.g. {@code testrunner-server-lab FhirPathOnResourcesIT}
 */
public record NoteView(@Nonnull String id, @Nonnull String text, @Nonnull String pinnedBy) {
}
