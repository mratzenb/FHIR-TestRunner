package at.hl7.testing.runner.workbench.generate;

import jakarta.annotation.Nonnull;
import jakarta.annotation.Nullable;

/**
 * A draft in a list.
 *
 * @param id          the id
 * @param suite       the suite
 * @param generator   the generator, {@code manual} for kept text
 * @param label       what the UI shows
 * @param version     the FHIR version
 * @param createdAt   when it was made
 * @param testScripts how many TestScripts it holds
 * @param fixtures    how many fixtures it holds
 * @param savedAt     when it was saved to the suite, {@code null} if it was not
 */
public record DraftSummary(@Nonnull String id, @Nonnull String suite, @Nonnull String generator, @Nonnull String label,
                           @Nonnull String version, @Nonnull String createdAt, int testScripts, int fixtures,
                           @Nullable String savedAt) {
}
