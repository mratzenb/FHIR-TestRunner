package at.hl7.testing.runner.workbench.ig;

import jakarta.annotation.Nonnull;
import jakarta.annotation.Nullable;

import java.nio.file.Path;
import java.util.List;

/**
 * An IG entry resolved for use: what a validator is told to load, where it is, and the profiles it defines – the one
 * resolution that validation, profile coverage and generation share (ADR-0036).
 *
 * @param entryId      the id of the IG entry
 * @param name         the name of the entry
 * @param source       what the validator is told to load: {@code name#version} with the version found for a package, the
 *                     absolute path of a folder or a file (the version asked for may move, the one found does not)
 * @param packageName  the package name, {@code null} for a folder or a file
 * @param version      the version found, {@code null} for a folder or a file
 * @param directory    the folder of the package, the folder, or the file; {@code null} if it was not found
 * @param fhirVersions the FHIR versions it is for
 * @param profiles     the profiles it defines
 * @param resolved     whether it was found and read; if not, {@code problems} says why and nothing is validated with it
 * @param problems     what is wrong with it
 */
public record UsedIg(@Nonnull String entryId, @Nonnull String name, @Nonnull String source,
                     @Nullable String packageName, @Nullable String version, @Nullable Path directory,
                     @Nonnull List<String> fhirVersions, @Nonnull List<IgProfileView> profiles, boolean resolved,
                     @Nonnull List<String> problems) {

    public UsedIg {
        fhirVersions = List.copyOf(fhirVersions);
        profiles = List.copyOf(profiles);
        problems = List.copyOf(problems);
    }
}
