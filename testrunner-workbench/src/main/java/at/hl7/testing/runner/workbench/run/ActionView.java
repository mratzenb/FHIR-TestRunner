package at.hl7.testing.runner.workbench.run;

import jakarta.annotation.Nonnull;
import jakarta.annotation.Nullable;

/**
 * An operation or an assertion of a TestScript, as the run decided it (ADR-0030: the vocabulary of the report model).
 *
 * @param kind        {@code operation} or {@code assert}
 * @param description what it does, in words
 * @param outcome     {@code pass}, {@code fail}, {@code error} or {@code skip}
 * @param message     why it failed or errored; a warning's text
 * @param requestId   the request that led to it, e.g. {@code REQ-0007}: the exchange is at {@code runs/{id}/exchanges/{requestId}}
 * @param warning     whether the assertion holds but the run has something to say (a {@code warningOnly} assertion that failed)
 */
public record ActionView(@Nonnull String kind, @Nonnull String description, @Nonnull String outcome,
                         @Nullable String message, @Nullable String requestId, boolean warning) {
}
