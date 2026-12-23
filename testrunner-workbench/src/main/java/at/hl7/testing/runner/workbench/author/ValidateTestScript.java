package at.hl7.testing.runner.workbench.author;

import jakarta.annotation.Nullable;

/**
 * A TestScript to validate against the base specification of its version.
 *
 * @param file        the file of the suite to read, when there is no {@code text}
 * @param text        the text
 * @param validatorId the validator to use, {@code null} to route by version
 */
public record ValidateTestScript(@Nullable String file, @Nullable String text, @Nullable String validatorId) {
}
