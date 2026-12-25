package at.hl7.testing.runner.workbench.workspace;

import jakarta.annotation.Nonnull;
import jakarta.annotation.Nullable;

import java.util.List;
import java.util.Locale;

/**
 * A validator the workbench can use (ADR-0035), for **one FHIR version**. It holds **no IGs**: they come from the suite a
 * validation is for, as in the runner. Two kinds:
 *
 * <ul>
 *   <li>{@code managed}: started by the workbench from the configured jar ({@code workbench.validation.*}), a process per
 *       validation or a server – whatever the configuration says; it stops with the workbench;</li>
 *   <li>{@code attach}: a validator server that is already running, which is never started or stopped; it declares the version
 *       and the IGs it was started with, and is used only for what it declares.</li>
 * </ul>
 *
 * @param id          the stable id, used in URLs
 * @param name        what the UI shows
 * @param mode        {@code managed} or {@code attach}
 * @param fhirVersion {@code R4} or {@code R5}
 * @param url         attach only: the base URL of the running validator server
 * @param igs         attach only: the IGs the validator was started with ({@code -ig}), as in {@code suites[n].igs}
 * @param allowRemote attach only: whether {@code url} may name another machine; the resources that are validated are sent there
 * @param note        a note for people
 */
public record ValidatorProfile(@Nonnull String id, @Nonnull String name, @Nonnull String mode,
                               @Nonnull String fhirVersion, @Nullable String url, @Nonnull List<String> igs,
                               boolean allowRemote, @Nullable String note) {

    public static final String MANAGED = "managed";
    public static final String ATTACH = "attach";

    public ValidatorProfile(@Nonnull String id, @Nonnull String name, @Nullable String mode,
                            @Nonnull String fhirVersion, @Nullable String url, @Nullable List<String> igs,
                            boolean allowRemote, @Nullable String note) {
        this.id = id;
        this.name = name;
        this.mode = mode == null || mode.isBlank() ? ATTACH : mode.trim().toLowerCase(Locale.ROOT);
        this.fhirVersion = fhirVersion;
        this.url = url == null || url.isBlank() ? null : url.trim();
        this.igs = igs == null ? List.of() : List.copyOf(igs);
        this.allowRemote = allowRemote;
        this.note = note == null || note.isBlank() ? null : note;
    }

    /** A copy with this id. */
    @Nonnull
    public ValidatorProfile withId(@Nonnull String newId) {
        return new ValidatorProfile(newId, name, mode, fhirVersion, url, igs, allowRemote, note);
    }
}
