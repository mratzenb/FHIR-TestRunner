package at.hl7.testing.runner.core.ig;

import jakarta.annotation.Nonnull;
import jakarta.annotation.Nullable;

import java.nio.file.Path;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * A FHIR package in the package cache, as a run resolves it.
 *
 * @param name             the package name, e.g. {@code example.ig}
 * @param requestedVersion the version as asked for: {@code 2.1.0}, {@code 2.1.x}, {@code current},
 *                         {@code current$<branch>} or {@code dev}
 * @param version          the version it has in the cache: for {@code 2.1.x} the highest patch release found
 *                         ({@code 2.1.3}); a CI build and a local build keep {@code current} and {@code dev}, whose
 *                         build is told by {@link #date()}
 * @param directory        its {@code package/} folder
 * @param origin           where it came from now
 * @param checksum         whether its bytes were checked
 * @param fhirVersions     the FHIR versions it is for ({@code fhirVersions} of {@code package.json}), e.g. {@code 4.0.1}
 * @param dependencies     the packages it depends on, as {@code package.json} lists them (name to version), without the
 *                         core package of its FHIR version, which the validator always has
 * @param exampleDirectory the folder of its examples, below {@link #directory()}
 * @param date             when it was built ({@code date} of {@code package.json}, e.g. {@code 20250127103659}), empty if
 *                         it says nothing
 * @param canonical        its canonical URL, empty if it has none
 * @param title            its title, empty if it has none
 */
public record ResolvedPackage(@Nonnull String name, @Nonnull String requestedVersion, @Nonnull String version,
                              @Nonnull Path directory, @Nonnull Origin origin, @Nonnull ChecksumState checksum,
                              @Nonnull List<String> fhirVersions, @Nonnull Map<String, String> dependencies,
                              @Nonnull String exampleDirectory, @Nonnull String date, @Nonnull String canonical,
                              @Nonnull String title) {

    public ResolvedPackage {
        fhirVersions = List.copyOf(fhirVersions);
        dependencies = Collections.unmodifiableMap(new LinkedHashMap<>(dependencies));
    }

    /** {@code name#version}, the folder of the package in the cache, and what a validator is told to load. */
    @Nonnull
    public String id() {
        return name + "#" + version;
    }

    /**
     * Whether what was asked for can be another package tomorrow: a wildcard, a CI build or a local build. An exact
     * release does not move.
     */
    public boolean moving() {
        return !requestedVersion.equals(version) || requestedVersion.equals("dev")
                || requestedVersion.startsWith("current");
    }

    /** A copy that was asked for as {@code requested}. */
    @Nonnull
    ResolvedPackage asRequested(@Nonnull String requested) {
        return new ResolvedPackage(name, requested, version, directory, origin, checksum, fhirVersions, dependencies,
                exampleDirectory, date, canonical, title);
    }

    /** A copy with another origin and checksum state. */
    @Nonnull
    ResolvedPackage from(@Nonnull Origin newOrigin, @Nonnull ChecksumState newChecksum) {
        return new ResolvedPackage(name, requestedVersion, version, directory, newOrigin, newChecksum, fhirVersions,
                dependencies, exampleDirectory, date, canonical, title);
    }

    /** The manifest of the package, {@code package.json}. */
    @Nullable
    Path manifestFile() {
        return directory.resolve("package.json");
    }
}
