package at.hl7.testing.runner.workbench.ig;

import jakarta.annotation.Nonnull;
import jakarta.annotation.Nullable;

import java.util.List;

/**
 * What <em>Check</em> of an IG entry found: the IG resolved exactly as a run would (ADR-0036). A problem keeps a suite
 * that uses the IG from running, as the runner does with exit code 2; a warning is something to know.
 *
 * @param id               the id of the entry
 * @param source           the source as the entry names it
 * @param kind             {@code package}, {@code folder}, {@code file} or {@code unknown}
 * @param name             the package name; none for a folder or a file
 * @param requestedVersion the version as asked for ({@code 2.1.x}, {@code current}); none for a folder or a file
 * @param version          the version found ({@code 2.1.3}); none for a folder or a file, which have none
 * @param origin           where a package came from now: {@code cache} (it was there), {@code registry} or
 *                         {@code ci-build} (downloaded now); none for a folder or a file
 * @param checksum         {@code verified}, {@code absent} (downloaded, but nothing to check it against – CI builds, a
 *                         few old packages) or {@code not-checked} (from the cache, or a local copy)
 * @param moving           whether what was named can be something else tomorrow: {@code 2.1.x}, {@code current},
 *                         {@code dev}
 * @param localCopy        whether it is a folder or a file: no version, can drift from the IG it was copied from
 * @param resolved         whether the IG itself was found and read
 * @param date             when the package was built; empty if unknown
 * @param fhirVersions     the FHIR versions it is for
 * @param dependencies     the packages it depends on, directly or not
 * @param profileCount     how many profiles it defines, see the profiles resource for the list
 * @param notIndexed       files that look like StructureDefinitions and could not be read, each with the reason
 * @param problems         what is wrong with it
 * @param warnings         what to know: no checksum, a reference that moves, a local copy, a FHIR version that does not
 *                         fit the entry or a suite
 * @param usedBy           the names of the suites that use it
 */
public record IgCheck(@Nonnull String id, @Nonnull String source, @Nonnull String kind, @Nullable String name,
                      @Nullable String requestedVersion, @Nullable String version, @Nullable String origin,
                      @Nonnull String checksum, boolean moving, boolean localCopy, boolean resolved,
                      @Nonnull String date, @Nonnull List<String> fhirVersions,
                      @Nonnull List<IgDependencyView> dependencies, int profileCount, @Nonnull List<String> notIndexed,
                      @Nonnull List<String> problems, @Nonnull List<String> warnings, @Nonnull List<String> usedBy) {

    public IgCheck {
        fhirVersions = List.copyOf(fhirVersions);
        dependencies = List.copyOf(dependencies);
        notIndexed = List.copyOf(notIndexed);
        problems = List.copyOf(problems);
        warnings = List.copyOf(warnings);
        usedBy = List.copyOf(usedBy);
    }
}
