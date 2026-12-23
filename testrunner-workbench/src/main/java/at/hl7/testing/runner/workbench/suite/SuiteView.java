package at.hl7.testing.runner.workbench.suite;

import jakarta.annotation.Nonnull;
import jakarta.annotation.Nullable;

import java.util.List;

/**
 * A suite of the workspace as the UI shows it. Nothing is resolved here; see {@link SuiteIgs} for the IGs.
 *
 * @param name        the name
 * @param path        the folder, relative to the workspace if it is inside, else absolute
 * @param exists      whether the folder exists
 * @param fhirVersion {@code AUTO}, {@code R4} or {@code R5}
 * @param igs         the ids of the IG entries it uses, in this order
 * @param server      the id of the server it runs against; none if it is not set
 * @param note        a note for people
 */
public record SuiteView(@Nonnull String name, @Nonnull String path, boolean exists, @Nonnull String fhirVersion,
                        @Nonnull List<String> igs, @Nullable String server, @Nullable String note) {

    public SuiteView {
        igs = List.copyOf(igs);
    }
}
