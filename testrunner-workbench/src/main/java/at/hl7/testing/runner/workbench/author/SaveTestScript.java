package at.hl7.testing.runner.workbench.author;

import jakarta.annotation.Nonnull;
import jakarta.annotation.Nullable;

/**
 * A TestScript to put into a suite: added (a new file) or edited (the file the request names). The text is written as it is.
 *
 * @param name    the file name, {@code TestScript-<name>.json|xml}; for an edit the file that is replaced; for an add,
 *                {@code null} takes the suggested name
 * @param text    the text
 * @param replace for an add: whether a file of this name may be replaced; an edit always replaces the file it names
 */
public record SaveTestScript(@Nullable String name, @Nonnull String text, boolean replace) {
}
