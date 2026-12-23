package at.hl7.testing.runner.workbench.generate;

import jakarta.annotation.Nonnull;

import java.util.List;

/**
 * What <em>save to suite</em> wrote.
 *
 * @param draft the draft, now marked as saved, with the state of each artifact as it was written
 * @param files what was written, fixtures first so that a TestScript never refers to a file that is not there yet
 */
public record SavedDraft(@Nonnull DraftView draft, @Nonnull List<SavedFile> files) {

    public SavedDraft {
        files = List.copyOf(files);
    }

    /**
     * A file that was written.
     *
     * @param artifact the artifact's id
     * @param kind     {@code testscript} or {@code fixture}
     * @param file     the file name
     * @param replaced whether it replaced a file
     */
    public record SavedFile(@Nonnull String artifact, @Nonnull String kind, @Nonnull String file, boolean replaced) {
    }
}
