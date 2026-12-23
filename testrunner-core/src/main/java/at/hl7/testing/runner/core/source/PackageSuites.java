package at.hl7.testing.runner.core.source;

import at.hl7.testing.runner.core.config.HttpConfig;
import at.hl7.testing.runner.core.config.PackagesConfig;
import at.hl7.testing.runner.core.config.SuiteConfig;
import at.hl7.testing.runner.core.ig.PackageException;
import at.hl7.testing.runner.core.ig.PackageResolver;
import at.hl7.testing.runner.core.ig.ResolvedPackage;
import at.hl7.testing.runner.core.model.FhirVersion;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Turns suites read from FHIR packages ({@link SuiteConfig#packageId()}) into suites with a folder, before the run.
 *
 * <p>Finding the package – the package cache, the registry, the CI builds, the verification of a download – is the job
 * of {@link PackageResolver}, which is also what shows a person what a run would load ({@code ig.ImplementationGuides});
 * this class only reads what a suite needs from the package. From the package's {@code package.json}: the FHIR version
 * ({@code fhirVersions}), the example folder ({@code directories.example}, IG Publisher packages: {@code example} or
 * {@code examples}) and the dependencies, which become further IGs of the suite (the core package of the FHIR version
 * is left out, the validator always has it). With {@code dependencies} the dependencies are resolved like the package
 * itself, transitively, so the validator finds every package verified in the cache; a {@code dev} dependency missing in
 * the cache is taken from the CI build, as the validator does.
 *
 * <p>One instance resolves the suites of one run, on one thread; {@link #close()} releases the downloads' HTTP client.
 */
public final class PackageSuites implements AutoCloseable {

    private static final Logger log = LoggerFactory.getLogger(PackageSuites.class);

    private final PackageResolver packages;

    /** Downloads with a JDK HTTP client built from {@code http}. */
    public PackageSuites(PackagesConfig config, HttpConfig http) {
        this(new PackageResolver(config, http));
    }

    /** @param downloader closed by {@link #close()} */
    public PackageSuites(PackagesConfig config, PackageResolver.PackageDownloader downloader) {
        this(new PackageResolver(config, downloader));
    }

    private PackageSuites(PackageResolver packages) {
        this.packages = packages;
    }

    /**
     * Resolves the suites read from packages; other suites are returned as they are.
     *
     * @param dependencies whether the packages the suites' packages depend on are needed (they are only for the
     *                     validator): then they are resolved transitively and become the suites' IGs with the version
     *                     resolved; otherwise the direct dependencies become IGs as written
     * @throws PackageException if a package cannot be found, downloaded, verified or read
     */
    public List<SuiteConfig> resolve(List<SuiteConfig> suites, boolean dependencies) {
        List<SuiteConfig> result = new ArrayList<>();
        for (SuiteConfig suite : suites) {
            result.add(suite.packageId() == null ? suite : resolve(suite, dependencies));
        }
        return result;
    }

    /** Closes the downloader, e.g. its HTTP client. */
    @Override
    public void close() {
        packages.close();
    }

    private SuiteConfig resolve(SuiteConfig suite, boolean dependencies) {
        String packageId = suite.packageId();
        if (!PackageResolver.isPackageId(packageId)) {
            throw new PackageException("Suite '" + suite.name() + "': '" + packageId + "' is no package id with version,"
                    + " e.g. hl7.at.fhir.core.r4#2.1.0, #2.1.x, #current or #dev");
        }
        ResolvedPackage pkg = packages.resolve(packageId);
        FhirVersion version = fhirVersion(pkg);
        List<String> igs = new ArrayList<>();
        igs.add(pkg.id());
        if (dependencies) {
            packages.dependencies(pkg, true).forEach(d -> igs.add(d.id()));
        } else {
            pkg.dependencies().forEach((name, listed) -> igs.add(name + "#" + listed));
        }
        SuiteConfig result = suite.withPackage(pkg.directory(), Path.of(pkg.exampleDirectory()), version, igs);
        log.info("Suite '{}' read from package {} (FHIR {}, {}{})", suite.name(), pkg.id(), version, pkg.directory(),
                igs.size() == 1 ? "" : ", depends on " + igs.subList(1, igs.size()));
        return result;
    }

    private static FhirVersion fhirVersion(ResolvedPackage pkg) {
        if (pkg.fhirVersions().isEmpty()) {
            throw new PackageException("Package " + pkg.id() + " names no FHIR version (fhirVersions in package.json)");
        }
        try {
            return FhirVersion.parse(pkg.fhirVersions().getFirst());
        } catch (IllegalArgumentException e) {
            throw new PackageException("Package " + pkg.id() + ": " + e.getMessage(), e);
        }
    }
}
