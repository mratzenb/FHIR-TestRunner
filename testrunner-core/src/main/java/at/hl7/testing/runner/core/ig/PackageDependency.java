package at.hl7.testing.runner.core.ig;

import jakarta.annotation.Nonnull;
import jakarta.annotation.Nullable;

/**
 * A package another package depends on, directly or not.
 *
 * @param name       the package name
 * @param version    the version as the package that needs it lists it
 * @param requiredBy {@code name#version} of the package that lists it
 * @param status     whether the runner could resolve it
 * @param resolved   the package as resolved; {@code null} unless {@code status} is {@link Status#RESOLVED}
 * @param problem    why it was not resolved, naming the package that needs it; {@code null} if it was
 */
public record PackageDependency(@Nonnull String name, @Nonnull String version, @Nonnull String requiredBy,
                                @Nonnull Status status, @Nullable ResolvedPackage resolved, @Nullable String problem) {

    /** What became of a dependency. */
    public enum Status {

        /** It is in the cache, found or downloaded and verified as for any package. */
        RESOLVED,

        /** It cannot be read as a package and version (an npm alias, a version range); the validator gets it as written. */
        LEFT_TO_VALIDATOR,

        /** It cannot be found, downloaded, verified or read. */
        UNRESOLVABLE
    }

    /** The package id for a validator: the version found for a resolved dependency, else as written. */
    @Nonnull
    public String id() {
        return resolved != null ? resolved.id() : name + "#" + version;
    }
}
