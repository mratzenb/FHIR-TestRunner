package at.hl7.testing.runner.workbench.generate;

import jakarta.annotation.Nullable;

/**
 * A change to an artifact of a draft: the author fixes what did not pass. What is absent is left as it is.
 *
 * @param name        the file name
 * @param content     the text
 * @param expectation {@code valid} or {@code invalid} for a fixture
 * @param reason      why a fixture is meant to be invalid
 */
public record UpdateArtifact(@Nullable String name, @Nullable String content, @Nullable String expectation,
                             @Nullable String reason) {
}
