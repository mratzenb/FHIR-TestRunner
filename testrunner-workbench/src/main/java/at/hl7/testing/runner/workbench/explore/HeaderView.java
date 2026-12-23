package at.hl7.testing.runner.workbench.explore;

import jakarta.annotation.Nonnull;

/**
 * One header field. The value of a header that carries credentials is masked ({@code Bearer ***}).
 *
 * @param name  the name as sent or received
 * @param value the value
 */
public record HeaderView(@Nonnull String name, @Nonnull String value) {
}
