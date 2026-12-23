package at.hl7.testing.runner.workbench.author;

import jakarta.annotation.Nonnull;

/**
 * A fixture with its text, as it is, for the editor.
 *
 * @param entry    what is known of the fixture
 * @param text     the text
 * @param writable whether the workbench may write it: the suite is below the workspace
 */
public record FixtureDetail(@Nonnull FixtureEntry entry, @Nonnull String text, boolean writable) {
}
