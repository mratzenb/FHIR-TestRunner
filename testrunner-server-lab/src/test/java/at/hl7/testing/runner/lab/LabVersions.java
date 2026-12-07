package at.hl7.testing.runner.lab;

import at.hl7.testing.runner.core.model.FhirVersion;

import java.util.Arrays;
import java.util.List;

/**
 * The FHIR versions the lab runs on: {@code -Dlab.versions=R4,R5} (or {@code LAB_VERSIONS}), by default every version
 * the lab has a server for ({@link LabServer#versions()}). The experiments run once per version
 * ({@link EachVersion}); {@code -Dlab.versions=R4} leaves R5 out, and its server is not started.
 */
final class LabVersions {

    static final String PROPERTY = "lab.versions";
    static final String ENV = "LAB_VERSIONS";

    private LabVersions() {
    }

    /** The versions to run on, in the order of {@link FhirVersion}. */
    static List<FhirVersion> enabled() {
        String value = System.getProperty(PROPERTY, System.getenv(ENV));
        if (value == null || value.isBlank()) {
            return List.copyOf(LabServer.versions());
        }
        return parse(value);
    }

    /**
     * @param text versions separated by commas or blanks, e.g. {@code R4,R5} or {@code r5}
     * @throws IllegalArgumentException if a version is unknown or has no lab server
     */
    static List<FhirVersion> parse(String text) {
        List<FhirVersion> versions = Arrays.stream(text.trim().split("[,\\s]+")).map(FhirVersion::parse).distinct()
                .sorted().toList();
        for (FhirVersion version : versions) {
            if (!LabServer.versions().contains(version)) {
                throw new IllegalArgumentException("The lab has servers for " + LabServer.versions() + ", not for "
                        + version + " (asked for: " + text + ")");
            }
        }
        return versions;
    }
}
