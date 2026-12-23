package at.hl7.testing.runner.workbench.generator;

import jakarta.annotation.Nonnull;
import jakarta.annotation.Nullable;

/**
 * What a generator uses while it works: it reports progress and learns that the author cancelled (ADR-0037). A generator
 * checks {@link #checkCancelled()} before each step that takes time and **first thing when it starts**; once cancelled it
 * does no more work.
 */
public interface GenerationContext {

    /**
     * Tells the author what is happening.
     *
     * @param message  what the generator is doing now
     * @param fraction how far it is, 0 to 1, {@code null} if it does not know
     */
    void progress(@Nonnull String message, @Nullable Double fraction);

    /** Whether the author cancelled, or a limit of time ran out. */
    boolean isCancelled();

    /** The most artifacts a result may have; more is a {@link GenerationException}. */
    int maxArtifacts();

    /** The most characters an artifact's content may have. */
    int maxArtifactCharacters();

    /** @throws GenerationCancelledException if {@link #isCancelled()} */
    default void checkCancelled() {
        if (isCancelled()) {
            throw new GenerationCancelledException();
        }
    }
}
