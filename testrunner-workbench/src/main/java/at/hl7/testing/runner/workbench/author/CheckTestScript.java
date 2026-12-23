package at.hl7.testing.runner.workbench.author;

import jakarta.annotation.Nullable;

/**
 * A TestScript to check: the text as it is being written, or a file of the suite as it is saved.
 *
 * @param file the file of the suite to read, when there is no {@code text}; with a {@code text} it is the name the text is
 *             checked as
 * @param text the text; checked as it is, nothing is saved
 */
public record CheckTestScript(@Nullable String file, @Nullable String text) {
}
