package at.hl7.testing.runner.workbench.ig;

import jakarta.annotation.Nonnull;
import jakarta.annotation.Nullable;

/**
 * A package an IG depends on, directly or not, and how it resolved.
 *
 * @param name       the package name
 * @param version    the version as the package that needs it lists it
 * @param requiredBy {@code name#version} of the package that lists it
 * @param status     {@code resolved}, {@code left-to-validator} (an npm alias or a range, which the validator takes as
 *                   written) or {@code unresolvable}
 * @param origin     where it came from now ({@code cache}, {@code registry}, {@code ci-build}); none unless resolved
 * @param checksum   {@code verified}, {@code absent} or {@code not-checked}; none unless resolved
 * @param problem    why it did not resolve; none if it did
 */
public record IgDependencyView(@Nonnull String name, @Nonnull String version, @Nonnull String requiredBy,
                               @Nonnull String status, @Nullable String origin, @Nullable String checksum,
                               @Nullable String problem) {
}
