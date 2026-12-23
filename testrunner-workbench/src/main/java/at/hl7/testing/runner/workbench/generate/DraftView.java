package at.hl7.testing.runner.workbench.generate;

import jakarta.annotation.Nonnull;
import jakarta.annotation.Nullable;

import java.util.List;
import java.util.Map;

/**
 * A draft: the result of a generation, or text the author kept because it did not pass the gates (ADR-0034, ADR-0037). It lives
 * in the workspace (a folder with the artifacts as they are and the provenance), so a reload loses nothing, and the runner does
 * not see it. <em>Save to suite</em> writes the whole result at once, after the author has seen the files and the state of
 * each.
 *
 * @param id               the id
 * @param suite            the suite it is for
 * @param generator        the generator, {@code manual} for text the author kept
 * @param generatorVersion the generator's version
 * @param label            what the UI shows
 * @param version          the FHIR version
 * @param createdAt        when it was made
 * @param options          the options it was generated with
 * @param seed             the seed, if there was one
 * @param target           what it was generated for, in words (never a server's URL)
 * @param notes            what the generator skipped, assumed or invented, as a whole
 * @param artifacts        the files-to-be with their state
 * @param savedAt          when it was saved to its suite, {@code null} if it was not
 * @param savedFiles       the files it was saved as
 */
public record DraftView(@Nonnull String id, @Nonnull String suite, @Nonnull String generator,
                        @Nonnull String generatorVersion, @Nonnull String label, @Nonnull String version,
                        @Nonnull String createdAt, @Nonnull Map<String, String> options, @Nullable Long seed,
                        @Nonnull String target, @Nonnull List<String> notes, @Nonnull List<ArtifactView> artifacts,
                        @Nullable String savedAt, @Nonnull List<String> savedFiles) {

    public DraftView {
        options = Map.copyOf(options);
        notes = List.copyOf(notes);
        artifacts = List.copyOf(artifacts);
        savedFiles = List.copyOf(savedFiles);
    }
}
