package at.hl7.testing.runner.workbench.generate;

import jakarta.annotation.Nonnull;
import jakarta.annotation.Nullable;

/**
 * One thing the response of an exchange suggests to assert or keep (ADR-0034), with what the runner would decide about it.
 *
 * @param id        the id to give the generator; a function of the exchange
 * @param label     what it says
 * @param kind      {@code assertion}, or {@code variable} for an id kept in a variable
 * @param defaultOn whether it is chosen unless the author says otherwise: only the status
 * @param outcome   the preview: {@code pass}, {@code fail} or {@code error}; none for a variable
 * @param message   what the engine said, for a fail or an error
 * @param described the assertion as a report would describe it
 */
public record SuggestionView(@Nonnull String id, @Nonnull String label, @Nonnull String kind, boolean defaultOn,
                             @Nullable String outcome, @Nullable String message, @Nullable String described) {
}
