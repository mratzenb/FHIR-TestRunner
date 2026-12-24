package at.hl7.testing.runner.workbench.author;

import jakarta.annotation.Nonnull;

/**
 * An element with its value as text.
 *
 * @param name  the element
 * @param value its value: {@code true} for a boolean, the code of a coding
 */
public record StructureField(@Nonnull String name, @Nonnull String value) {
}
