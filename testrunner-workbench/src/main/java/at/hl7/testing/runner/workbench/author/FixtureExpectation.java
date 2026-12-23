package at.hl7.testing.runner.workbench.author;

import jakarta.annotation.Nonnull;
import jakarta.annotation.Nullable;

/**
 * What the author means a fixture to be: {@code valid} (the default; the mark is removed) or {@code invalid}.
 *
 * @param expectation {@code valid} or {@code invalid}
 * @param reason      why it is meant to be invalid
 */
public record FixtureExpectation(@Nonnull String expectation, @Nullable String reason) {
}
