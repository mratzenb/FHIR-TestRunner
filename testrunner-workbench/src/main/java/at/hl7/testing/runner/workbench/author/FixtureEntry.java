package at.hl7.testing.runner.workbench.author;

import jakarta.annotation.Nonnull;
import jakarta.annotation.Nullable;

import java.time.Instant;
import java.util.List;

/**
 * A fixture of a suite: a file of its {@code Example_Instances/}, with what the workbench knows without a validator
 * (ADR-0038): what the resource is, which profiles it claims, who uses it, what the author means it to be.
 *
 * @param file         the file name
 * @param format       {@code json} or {@code xml}
 * @param resourceType the {@code resourceType}, {@code null} if it is no FHIR resource (a JSON Patch document)
 * @param resourceId   its {@code id}, may be {@code null}
 * @param claims       the profiles it claims ({@code meta.profile}), each of which it is validated against
 * @param expectation  {@code valid} (the default) or {@code invalid}: meant to be invalid, e.g. a negative example
 * @param reason       why it is meant to be invalid
 * @param usedBy       the TestScripts that use it, and where
 * @param unused       whether no TestScript of the suite uses it – shown, not an error
 * @param versions     the FHIR versions of the TestScripts that use it
 * @param problems     what is wrong with it as a file: not readable, not a resource, a name that does not match, used by
 *                     TestScripts of different FHIR versions
 * @param size         its size in bytes
 * @param modified     when it was last written
 */
public record FixtureEntry(@Nonnull String file, @Nonnull String format, @Nullable String resourceType,
                           @Nullable String resourceId, @Nonnull List<String> claims, @Nonnull String expectation,
                           @Nullable String reason, @Nonnull List<FixtureUse> usedBy, boolean unused,
                           @Nonnull List<String> versions, @Nonnull List<String> problems, long size,
                           @Nonnull Instant modified) {

    public FixtureEntry {
        claims = List.copyOf(claims);
        usedBy = List.copyOf(usedBy);
        versions = List.copyOf(versions);
        problems = List.copyOf(problems);
    }
}
