package at.hl7.testing.runner.workbench.author;

import jakarta.annotation.Nonnull;

/**
 * A JSON or XML file of the workspace, read to be added to a suite (ADR-0034): <em>Add</em> is import – a file is pointed at, its
 * text shown, checked and, after the author confirms, written. Nothing is written by reading it.
 *
 * @param path   the path below the workspace
 * @param name   the file name
 * @param format {@code json} or {@code xml}
 * @param text   the text
 */
public record ImportedFile(@Nonnull String path, @Nonnull String name, @Nonnull String format, @Nonnull String text) {
}
