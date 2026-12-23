package at.hl7.testing.runner.workbench.generator;

import jakarta.annotation.Nonnull;

import java.util.List;

/**
 * What a generator returns: **a set of artifacts that belong together** – TestScripts and the fixtures they refer to
 * (ADR-0037) – and the notes of the generation as a whole. A result with no notes says nothing was assumed.
 *
 * @param artifacts the files-to-be
 * @param notes     what the generator skipped, assumed or invented, for the author to read next to the artifacts
 */
public record GenerationResult(@Nonnull List<Artifact> artifacts, @Nonnull List<String> notes) {

    public GenerationResult {
        artifacts = List.copyOf(artifacts);
        notes = List.copyOf(notes);
    }
}
