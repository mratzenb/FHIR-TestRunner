package at.hl7.testing.runner.workbench.common;

import jakarta.annotation.Nonnull;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/** Writes the files of the workspace so that a reader, or a crash, never meets half a file. */
public final class AtomicFiles {

    private AtomicFiles() {
    }

    /**
     * Writes {@code text} to a temporary file next to {@code file}, then puts it in its place; an existing file is replaced.
     * The folder is made if it is missing.
     *
     * @throws IOException if that fails; {@code file} is as it was then
     */
    public static void write(@Nonnull Path file, @Nonnull String text) throws IOException {
        Files.createDirectories(file.getParent());
        Path temporary = Files.createTempFile(file.getParent(), ".workbench-", ".tmp");
        try {
            Files.writeString(temporary, text, StandardCharsets.UTF_8);
            Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } finally {
            Files.deleteIfExists(temporary);
        }
    }
}
