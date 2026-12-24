package at.hl7.testing.runner.workbench.workspace;

import jakarta.annotation.Nonnull;
import jakarta.annotation.Nullable;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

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
 * @param fhirServers the server profile of each {@code TestScript.destination} index (1, 2, …), as
 *                    {@code suites[n].fhir-servers} (ADR-0019): a TestScript that addresses several servers is sent to these, and
 *                    needs every index it names mapped; none by default
 */
public record Suite(@Nonnull String name, @Nonnull String path, @Nonnull String fhirVersion,
                    @Nonnull List<String> igs, @Nullable String server, @Nullable String note,
                    @Nonnull Map<Integer, String> fhirServers) {

    public static final String AUTO = "AUTO";

    public Suite(@Nonnull String name, @Nonnull String path, @Nullable String fhirVersion,
                 @Nullable List<String> igs, @Nullable String server, @Nullable String note,
                 @Nullable Map<Integer, String> fhirServers) {
        this.name = name;
        this.path = path;
        this.fhirVersion = fhirVersion == null || fhirVersion.isBlank() ? AUTO : fhirVersion.trim();
        this.igs = igs == null ? List.of() : List.copyOf(igs);
        this.server = server == null || server.isBlank() ? null : server.trim();
        this.note = note == null || note.isBlank() ? null : note;
        this.fhirServers = fhirServers == null ? Map.of() : Collections.unmodifiableSortedMap(trimmed(fhirServers));
    }

    /** A suite without a mapping of destinations to servers. */
    public Suite(@Nonnull String name, @Nonnull String path, @Nullable String fhirVersion,
                 @Nullable List<String> igs, @Nullable String server, @Nullable String note) {
        this(name, path, fhirVersion, igs, server, note, null);
    }

    /** A copy that uses these IG entries. */
    @Nonnull
    public Suite withIgs(@Nonnull List<String> ids) {
        return new Suite(name, path, fhirVersion, ids, server, note, fhirServers);
    }

    private static TreeMap<Integer, String> trimmed(Map<Integer, String> given) {
        TreeMap<Integer, String> servers = new TreeMap<>();
        given.forEach((index, id) -> {
            if (index != null && id != null) {
                servers.put(index, id.trim());
            }
        });
        return servers;
    }
}
