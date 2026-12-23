package at.hl7.testing.runner.workbench.workspace;

import jakarta.annotation.Nonnull;
import jakarta.annotation.Nullable;

/**
 * An IG a person added to test against (ADR-0036). Not tied to a server; suites list the entries they use.
 *
 * @param id          the stable id, used in URLs
 * @param name        what the UI shows
 * @param source      where it comes from
 * @param fhirVersion {@code R4} or {@code R5}; of a package it is the package's, declared for a folder or a file
 * @param note        a note for people
 */
public record IgEntry(@Nonnull String id, @Nonnull String name, @Nonnull IgSource source, @Nullable String fhirVersion,
                      @Nullable String note) {

    public IgEntry(@Nonnull String id, @Nonnull String name, @Nonnull IgSource source, @Nullable String fhirVersion,
                   @Nullable String note) {
        this.id = id;
        this.name = name;
        this.source = source;
        this.fhirVersion = fhirVersion == null || fhirVersion.isBlank() ? null : fhirVersion.trim();
        this.note = note == null || note.isBlank() ? null : note;
    }

    /** A copy with this id. */
    @Nonnull
    public IgEntry withId(@Nonnull String newId) {
        return new IgEntry(newId, name, source, fhirVersion, note);
    }
}
