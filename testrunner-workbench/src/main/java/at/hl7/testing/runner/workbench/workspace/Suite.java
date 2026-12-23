package at.hl7.testing.runner.workbench.workspace;

import jakarta.annotation.Nonnull;
import jakarta.annotation.Nullable;

import java.util.List;

/**
 * A suite in use: a folder of TestScripts with the IGs it is validated against and the server it runs against
 * (ADR-0032). The folder is the runner's layout ({@code Test_Scripts}, {@code Example_Instances}, {@code Profiles}).
 *
 * @param name        the name, used in URLs and as the name of the suite in a run
 * @param path        the folder; relative to the workspace if it is inside, else absolute
 * @param fhirVersion {@code AUTO} (default), {@code R4} or {@code R5}, as {@code suites[n].fhir-version}
 * @param igs         the ids of the IG entries it uses, in this order
 * @param server      the id of the server profile it runs against; none if it is not set
 * @param note        a note for people
 */
public record Suite(@Nonnull String name, @Nonnull String path, @Nonnull String fhirVersion,
                    @Nonnull List<String> igs, @Nullable String server, @Nullable String note) {

    public static final String AUTO = "AUTO";

    public Suite(@Nonnull String name, @Nonnull String path, @Nullable String fhirVersion,
                 @Nullable List<String> igs, @Nullable String server, @Nullable String note) {
        this.name = name;
        this.path = path;
        this.fhirVersion = fhirVersion == null || fhirVersion.isBlank() ? AUTO : fhirVersion.trim();
        this.igs = igs == null ? List.of() : List.copyOf(igs);
        this.server = server == null || server.isBlank() ? null : server.trim();
        this.note = note == null || note.isBlank() ? null : note;
    }

    /** A copy that uses these IG entries. */
    @Nonnull
    public Suite withIgs(@Nonnull List<String> ids) {
        return new Suite(name, path, fhirVersion, ids, server, note);
    }
}
