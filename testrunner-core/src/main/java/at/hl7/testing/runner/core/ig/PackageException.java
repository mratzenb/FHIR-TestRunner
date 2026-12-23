package at.hl7.testing.runner.core.ig;

import jakarta.annotation.Nonnull;
import jakarta.annotation.Nullable;

/** A package cannot be used: it cannot be found, downloaded, verified or read. A run that needs it does not start. */
public final class PackageException extends RuntimeException {

    public PackageException(@Nonnull String message) {
        super(message);
    }

    public PackageException(@Nonnull String message, @Nullable Throwable cause) {
        super(message, cause);
    }
}
