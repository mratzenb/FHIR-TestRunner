package at.hl7.testing.runner.workbench.explore;

import jakarta.annotation.Nonnull;

/**
 * One value an expression found.
 *
 * @param type {@code boolean}, {@code integer}, {@code decimal}, {@code date}, {@code dateTime}, {@code time},
 *             {@code string} or {@code element} for FHIRPath; {@code text} for a JSONPath or XPath
 * @param text the value as text, as a message shows it
 */
public record ValueView(@Nonnull String type, @Nonnull String text) {
}
