package at.hl7.testing.runner.workbench.validate;

import jakarta.annotation.Nonnull;
import jakarta.annotation.Nullable;

/**
 * One issue of a validation, placed where the validator said: the expression and, where its OperationOutcome has them, the
 * line and column of the text, so that an editor can mark it (ADR-0035).
 *
 * @param severity   {@code fatal}, {@code error}, {@code warning} or {@code information}
 * @param message    what is wrong
 * @param expression where in the resource, e.g. {@code Patient.name}
 * @param line       the line of the text, 1-based
 * @param col        the column of the line, 1-based
 */
public record IssueView(@Nonnull String severity, @Nonnull String message, @Nullable String expression,
                        @Nullable Integer line, @Nullable Integer col) {
}
