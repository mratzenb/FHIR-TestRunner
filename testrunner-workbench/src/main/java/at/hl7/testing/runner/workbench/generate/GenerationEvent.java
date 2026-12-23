package at.hl7.testing.runner.workbench.generate;

import jakarta.annotation.Nonnull;
import jakarta.annotation.Nullable;

/**
 * An event of a generation, for the stream the web module serves (ADR-0030): {@code generation-started},
 * {@code generation-progress}, {@code generation-finished}, {@code generation-failed}, {@code generation-stopped}. The sequence
 * number is the event id, so a client that reconnects asks for what it missed.
 *
 * @param sequence   1, 2, … within the generation
 * @param type       the event
 * @param generation the generation's id
 * @param message    what happened
 * @param fraction   how far it is, if known
 * @param draftId    the draft, with {@code generation-finished}
 */
public record GenerationEvent(long sequence, @Nonnull String type, @Nonnull String generation, @Nonnull String message,
                              @Nullable Double fraction, @Nullable String draftId) {
}
