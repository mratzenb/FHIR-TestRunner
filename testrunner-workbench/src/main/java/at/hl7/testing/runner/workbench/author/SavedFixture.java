package at.hl7.testing.runner.workbench.author;

import jakarta.annotation.Nonnull;

/**
 * A fixture that was written to a suite, with the state it was in.
 *
 * @param file  the file that was written
 * @param check what was found out about it
 */
public record SavedFixture(@Nonnull String file, @Nonnull FixtureCheck check) {
}
