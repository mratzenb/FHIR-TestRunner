package at.hl7.testing.runner.core.ig;

import at.hl7.testing.runner.core.config.HttpConfig;
import at.hl7.testing.runner.core.config.PackagesConfig;
import at.hl7.testing.runner.core.model.FhirVersion;
import jakarta.annotation.Nonnull;
import jakarta.annotation.Nullable;

import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Resolves an IG as a run does and describes it: which package and version, from where, with which checksum state, what
 * it depends on, which FHIR version it is for and which profiles it defines. What the runner would load for an entry of
 * {@code suites[n].igs}, shown before a run – never installed anywhere, and nothing about any particular IG is known
 * here: every IG is one like another.
 *
 * <p>An IG is named as the runner takes it ({@link at.hl7.testing.runner.core.config.SuiteConfig#igs()}): a package id
 * with version ({@code example.ig#2.1.x}, {@code #current}, {@code #dev}), a folder or a file. A package is
 * resolved by {@link PackageResolver}, which is what the run uses too: the package cache first, else the registry or the
 * CI builds, a download verified against the registry's checksum, the dependencies transitively. So <em>resolving
 * downloads</em>, into the cache that the validator and the IG Publisher share. Nothing else is written.
 *
 * <p>One instance, one thread; {@link #close()} releases the HTTP client of the downloads.
 */
public final class ImplementationGuides implements AutoCloseable {

    private final PackageResolver packages;

    /** Downloads with a JDK HTTP client built from {@code http}, the way a run does. */
    public ImplementationGuides(@Nonnull PackagesConfig config, @Nonnull HttpConfig http) {
        this(new PackageResolver(config, http));
    }

    /** @param downloader closed by {@link #close()} */
    public ImplementationGuides(@Nonnull PackagesConfig config, @Nonnull PackageResolver.PackageDownloader downloader) {
        this(new PackageResolver(config, downloader));
    }

    private ImplementationGuides(PackageResolver packages) {
        this.packages = packages;
    }

    /**
     * Describes an IG; a path that is not absolute is taken from the working directory, as the validator takes it.
     *
     * @see #describe(String, Path)
     */
    @Nonnull
    public IgDescription describe(@Nonnull String source) {
        return describe(source, null);
    }

    /**
     * Describes an IG. A folder or file that exists is that; otherwise a package id with version is a package, which is
     * resolved – and downloaded if it is not in the cache. Never throws for a problem of the IG: it is in
     * {@link IgDescription#problems()}.
     *
     * @param baseDir where a relative folder or file is looked for; {@code null} for the working directory
     */
    @Nonnull
    public IgDescription describe(@Nonnull String source, @Nullable Path baseDir) {
        String named = source.trim();
        Path path = path(named, baseDir);
        if (path != null && Files.isDirectory(path)) {
            return local(source, IgDescription.Kind.FOLDER, path, ProfileIndex.ofFolder(path));
        }
        if (path != null && Files.isRegularFile(path)) {
            return local(source, IgDescription.Kind.FILE, path, ProfileIndex.ofFile(path));
        }
        if (PackageResolver.isPackageId(named)) {
            return pack(source, named);
        }
        return new IgDescription(source, IgDescription.Kind.UNKNOWN, null, null, null, null, ChecksumState.NOT_CHECKED,
                false, null, "", List.of(), List.of(), List.of(), List.of(), List.of("'" + source + "' is neither a folder"
                + " or file that exists nor a package id with version (name#version, e.g. example.ig#2.1.0,"
                + " #2.1.x, #current or #dev)"), false);
    }

    /**
     * What is wrong with these IGs together, as the suite that uses them: an IG that cannot be used, one for another
     * FHIR version than the suite's, and a canonical URL that two of them define, which makes it ambiguous which
     * definition is used.
     *
     * @param igs     the IGs of one suite
     * @param version the suite's FHIR version; {@code null} if the suite is not pinned to one, then it is not checked
     * @return the problems, empty if there are none
     */
    @Nonnull
    public static List<String> suiteProblems(@Nonnull List<IgDescription> igs, @Nullable FhirVersion version) {
        List<String> problems = new ArrayList<>();
        Map<String, Set<String>> definedBy = new LinkedHashMap<>();
        for (IgDescription ig : igs) {
            if (!ig.resolved()) {
                problems.add("IG " + ig.source() + " cannot be used: " + String.join("; ", ig.problems()));
                continue;
            }
            if (version != null && !ig.fhirVersions().isEmpty() && ig.fhirVersions().stream().noneMatch(v -> is(v,
                    version))) {
                problems.add("IG " + ig.id() + " is for FHIR " + String.join(", ", ig.fhirVersions())
                        + ", the suite is FHIR " + version);
            }
            for (IgProfile profile : ig.profiles()) {
                definedBy.computeIfAbsent(profile.url(), url -> new LinkedHashSet<>()).add(ig.id());
            }
        }
        definedBy.forEach((url, by) -> {
            if (by.size() > 1) {
                problems.add("The canonical URL " + url + " is defined by " + String.join(" and ", by)
                        + ", so it is ambiguous which definition is used");
            }
        });
        return List.copyOf(problems);
    }

    /** Releases the HTTP client of the downloads. */
    @Override
    public void close() {
        packages.close();
    }

    private IgDescription local(String source, IgDescription.Kind kind, Path path, ProfileIndex index) {
        List<String> problems = new ArrayList<>();
        if (index.profiles().isEmpty() && index.notIndexed().isEmpty()) {
            problems.add(path + " holds no StructureDefinition: there is no profile in it");
        }
        return new IgDescription(source, kind, null, null, null, null, ChecksumState.NOT_CHECKED, false, path, "",
                sorted(index.fhirVersions()), List.of(), index.profiles(), index.notIndexed(), problems, true);
    }

    private IgDescription pack(String source, String id) {
        ResolvedPackage pkg;
        try {
            pkg = packages.resolve(id);
        } catch (PackageException e) {
            return new IgDescription(source, IgDescription.Kind.PACKAGE, null, null, null, null,
                    ChecksumState.NOT_CHECKED, false, null, "", List.of(), List.of(), List.of(), List.of(),
                    List.of(e.getMessage()), false);
        }
        List<PackageDependency> dependencies = packages.dependencies(pkg, false);
        ProfileIndex index = ProfileIndex.ofPackage(pkg.directory());
        List<String> problems = new ArrayList<>();
        dependencies.stream().filter(d -> d.status() == PackageDependency.Status.UNRESOLVABLE)
                .forEach(d -> problems.add(d.problem()));
        if (pkg.fhirVersions().isEmpty()) {
            problems.add("Package " + pkg.id() + " names no FHIR version (fhirVersions in package.json)");
        }
        if (index.profiles().isEmpty() && index.notIndexed().isEmpty()) {
            problems.add("Package " + pkg.id() + " holds no StructureDefinition: there is no profile in it");
        }
        return new IgDescription(source, IgDescription.Kind.PACKAGE, pkg.name(), pkg.requestedVersion(), pkg.version(),
                pkg.origin(), pkg.checksum(), pkg.moving(), pkg.directory(), pkg.date(), pkg.fhirVersions(),
                dependencies, index.profiles(), index.notIndexed(), problems, true);
    }

    private static Path path(String text, Path baseDir) {
        try {
            Path path = Path.of(text);
            return path.isAbsolute() || baseDir == null ? path : baseDir.resolve(path);
        } catch (InvalidPathException e) {
            return null;
        }
    }

    private static boolean is(String versionText, FhirVersion version) {
        try {
            return FhirVersion.parse(versionText) == version;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    private static List<String> sorted(Set<String> versions) {
        return versions.stream().sorted().toList();
    }
}
