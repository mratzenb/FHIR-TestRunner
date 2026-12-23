package at.hl7.testing.runner.workbench.generator;

import jakarta.annotation.Nonnull;
import jakarta.annotation.Nullable;

import java.nio.file.Path;

/**
 * An IG of the suite, resolved as a run resolves it (ADR-0036). A generator reads the definitions itself; the workbench
 * does not pass StructureDefinitions through its API.
 *
 * @param id       what the validator is told to load: {@code name#version} with the version found, or the absolute path
 * @param name     the package name, {@code null} for a folder or a file
 * @param version  the version found, {@code null} for a folder or a file
 * @param location the folder of the package, the folder, or the file
 */
public record IgLocation(@Nonnull String id, @Nullable String name, @Nullable String version,
                         @Nonnull Path location) {
}
