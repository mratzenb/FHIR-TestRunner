package at.hl7.testing.runner.core.evaluate;

import jakarta.annotation.Nonnull;

/**
 * One value an expression found.
 *
 * @param type the type it has: for FHIRPath {@code boolean}, {@code integer}, {@code decimal}, {@code date},
 *             {@code dateTime}, {@code time}, {@code string}, or {@code element} for a value that is no primitive (its
 *             JSON); for a JSONPath or XPath {@code text}, which is all they find
 * @param text the value as text, as a message shows it; a decimal as written, without an exponent
 */
public record EvaluatedValue(@Nonnull String type, @Nonnull String text) {
}
