package at.hl7.testing.runner.workbench.suite;

import jakarta.annotation.Nonnull;
import jakarta.annotation.Nullable;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * A suite of the workspace as the UI shows it. Nothing is resolved here; see {@link SuiteIgs} for the IGs.
 *
 * @param name        the name
 * @param path        the folder, relative to the workspace if it is inside, else absolute
 * @param exists      whether the folder exists
 * @param writable    whether the workbench may write there – TestScripts, fixtures, drafts that are saved: the folder is below
 *                    the workspace (ADR-0031); a suite outside it is read, never written
 * @param fhirVersion {@code AUTO}, {@code R4} or {@code R5}
 * @param igs         the ids of the IG entries it uses, in this order
 * @param server      the id of the server it runs against; none if it is not set
 * @param note        a note for people
 * @param fhirServers the server profile of each {@code TestScript.destination} index, for TestScripts that address several
 *                    servers (ADR-0019); empty if none is mapped
 */
public record SuiteView(@Nonnull String name, @Nonnull String path, boolean exists, boolean writable,
                        @Nonnull String fhirVersion,
                        @Nonnull List<String> igs, @Nullable String server, @Nullable String note,
                        @Nonnull Map<Integer, String> fhirServers) {

    public SuiteView {
        igs = List.copyOf(igs);
        fhirServers = Collections.unmodifiableSortedMap(new TreeMap<>(fhirServers));
    }
}
