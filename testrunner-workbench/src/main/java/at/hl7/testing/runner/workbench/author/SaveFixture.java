package at.hl7.testing.runner.workbench.author;

import jakarta.annotation.Nonnull;
import jakarta.annotation.Nullable;

/**
 * A fixture to put into a suite: added (a new file) or edited (the file the request names). The text is written as it is.
 *
 * @param name        the file name, {@code <Type>-<id>.json|xml}; for an edit the file that is replaced
 * @param text        the text
 * @param replace     for an add: whether an existing file of that name may be replaced
 * @param version     the FHIR version to validate as
 * @param expectation {@code valid} (default) or {@code invalid}: meant to be invalid, which is then marked
 * @param reason      why it is meant to be invalid
 */
public record SaveFixture(@Nonnull String name, @Nonnull String text, boolean replace, @Nullable String version,
                          @Nullable String expectation, @Nullable String reason) {
}
