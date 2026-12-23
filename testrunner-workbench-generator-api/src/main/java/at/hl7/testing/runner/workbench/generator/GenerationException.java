package at.hl7.testing.runner.workbench.generator;

import jakarta.annotation.Nonnull;
import jakarta.annotation.Nullable;

/** A generator could not generate; the message is for the author and says what to change. It holds no secret. */
public class GenerationException extends RuntimeException {

    public GenerationException(@Nonnull String message) {
        super(message);
    }

    public GenerationException(@Nonnull String message, @Nullable Throwable cause) {
        super(message, cause);
    }
}
