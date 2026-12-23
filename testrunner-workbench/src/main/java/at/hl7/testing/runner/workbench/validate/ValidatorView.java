package at.hl7.testing.runner.workbench.validate;

import jakarta.annotation.Nonnull;
import jakarta.annotation.Nullable;

import java.util.List;

/**
 * A validator the workbench can use, as the UI shows it.
 *
 * @param id          the id; {@code managed} is the one the workbench's own settings configure, which is for every version
 * @param name        what the UI shows
 * @param mode        {@code managed} or {@code attach}
 * @param fhirVersion the one FHIR version it is for; {@code null} for the managed validator of the settings, which is for any
 * @param url         attach only: where it runs
 * @param igs         attach only: the IGs it was started with
 * @param allowRemote attach only: whether it may be on another machine
 * @param note        a note for people
 * @param builtIn     whether it comes from the settings and cannot be changed here
 * @param problems    what keeps it from being used now: no jar, not reachable; empty if it looks usable
 */
public record ValidatorView(@Nonnull String id, @Nonnull String name, @Nonnull String mode, @Nullable String fhirVersion,
                            @Nullable String url, @Nonnull List<String> igs, boolean allowRemote, @Nullable String note,
                            boolean builtIn, @Nonnull List<String> problems) {

    public ValidatorView {
        igs = List.copyOf(igs);
        problems = List.copyOf(problems);
    }
}
