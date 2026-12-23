package at.hl7.testing.runner.core.ig;

import jakarta.annotation.Nonnull;
import jakarta.annotation.Nullable;

import java.nio.file.Path;
import java.util.List;

/**
 * What an IG is, as a run would load it: where it was found, which version, what it depends on and which profiles it
 * defines. Made by {@link ImplementationGuides#describe}, which never throws for a problem of the IG: the problems are
 * part of the description.
 *
 * @param source           the IG as it was named: a package id with version, a folder or a file
 * @param kind             what it turned out to be
 * @param name             the package name; {@code null} for a folder or a file
 * @param requestedVersion the version as asked for ({@code 2.1.x}, {@code current}); {@code null} for a folder or a file
 * @param version          the version found ({@code 2.1.3}); {@code null} for a folder or a file, which have none
 * @param origin           where a package came from now; {@code null} for a folder or a file
 * @param checksum         whether a package's bytes were checked; {@link ChecksumState#NOT_CHECKED} for a folder or a file
 * @param moving           whether what was named can be something else tomorrow: {@code 2.1.x}, {@code current},
 *                         {@code dev}
 * @param directory        the folder of the package, the folder, or the file; {@code null} if it was not found
 * @param date             when the package was built; empty if unknown
 * @param fhirVersions     the FHIR versions it is for: of a package its {@code fhirVersions}, of a folder or a file those
 *                         its StructureDefinitions name
 * @param dependencies     the packages a package depends on, directly or not, each with how it resolved; empty for a
 *                         folder or a file
 * @param profiles         the profiles it defines, in the order of their files
 * @param notIndexed       the files that look like StructureDefinitions and could not be read for a profile (XML, broken
 *                         JSON), each with the reason – never dropped silently
 * @param problems         what is wrong with it: not found, a dependency that cannot be resolved, no StructureDefinition
 *                         at all, no FHIR version; empty if there is nothing
 * @param resolved         whether the IG itself was found and read; with {@code false} a run that uses it does not start
 */
public record IgDescription(@Nonnull String source, @Nonnull Kind kind, @Nullable String name,
                            @Nullable String requestedVersion, @Nullable String version, @Nullable Origin origin,
                            @Nonnull ChecksumState checksum, boolean moving, @Nullable Path directory,
                            @Nonnull String date, @Nonnull List<String> fhirVersions,
                            @Nonnull List<PackageDependency> dependencies, @Nonnull List<IgProfile> profiles,
                            @Nonnull List<String> notIndexed, @Nonnull List<String> problems, boolean resolved) {

    public IgDescription {
        fhirVersions = List.copyOf(fhirVersions);
        dependencies = List.copyOf(dependencies);
        profiles = List.copyOf(profiles);
        notIndexed = List.copyOf(notIndexed);
        problems = List.copyOf(problems);
    }

    /** What an IG is. */
    public enum Kind {

        /** A FHIR package from the cache, the registry or the CI builds ({@code name#version}). */
        PACKAGE,

        /** A folder of definitions: a local copy, which has no version and can drift from the IG it was copied from. */
        FOLDER,

        /** One file of definitions: a local copy as well. */
        FILE,

        /** Neither: it names nothing that exists and is no package id; see the problems. */
        UNKNOWN
    }

    /**
     * What the validator is told to load: {@code name#version} with the version found for a package, the absolute path
     * of a folder or a file, else the source as written.
     */
    @Nonnull
    public String id() {
        if (kind == Kind.PACKAGE && name != null && version != null) {
            return name + "#" + version;
        }
        return directory != null ? directory.toAbsolutePath().normalize().toString() : source;
    }

    /** Whether it is a local copy of definitions rather than a package: a folder or a file. */
    public boolean isLocalCopy() {
        return kind == Kind.FOLDER || kind == Kind.FILE;
    }
}
