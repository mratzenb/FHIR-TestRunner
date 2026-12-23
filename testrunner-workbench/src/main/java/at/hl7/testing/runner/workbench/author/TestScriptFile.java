package at.hl7.testing.runner.workbench.author;

import jakarta.annotation.Nonnull;

import java.time.Instant;

/**
 * A TestScript file as it is, for the editor: the text is never changed by reading it (ADR-0034, ADR-0033: editing never goes
 * through the model, which would delete what the runner ignores).
 *
 * @param file     the file name
 * @param format   {@code json} or {@code xml}
 * @param text     the text
 * @param size     the size in bytes
 * @param modified when it was last written
 * @param writable whether the workbench may write it: the suite is below the workspace
 */
public record TestScriptFile(@Nonnull String file, @Nonnull String format, @Nonnull String text, long size,
                             @Nonnull Instant modified, boolean writable) {
}
