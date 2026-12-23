package at.hl7.testing.runner.workbench.generator;

import at.hl7.testing.runner.core.model.FhirVersion;
import jakarta.annotation.Nonnull;
import jakarta.annotation.Nullable;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * What a generator is told, in terms the workbench understands (ADR-0037). **No credential and no URL of a server** – if a
 * generator needs a response, the author chooses an exchange and it arrives as data.
 *
 * @param version       the FHIR version to generate for, one the generator declares
 * @param igs           the IGs of the suite, resolved, in the order the suite uses them
 * @param target        what to generate for
 * @param options       the options as text, by name; every option the generator declares has a value, its default if the
 *                      author gave none
 * @param seed          a seed for a generator that uses random data, {@code null} for none
 * @param existingNames the file names already in the suite, so that a result does not collide
 */
public record GenerationRequest(@Nonnull FhirVersion version, @Nonnull List<IgLocation> igs, @Nonnull Target target,
                                @Nonnull Map<String, String> options, @Nullable Long seed,
                                @Nonnull Set<String> existingNames) {

    public GenerationRequest {
        igs = List.copyOf(igs);
        options = Map.copyOf(options);
        existingNames = Set.copyOf(existingNames);
    }

    /** The value of an option, {@code fallback} if it has none. */
    @Nonnull
    public String option(@Nonnull String name, @Nonnull String fallback) {
        String value = options.get(name);
        return value == null || value.isEmpty() ? fallback : value;
    }

    /** Whether a boolean option is {@code true}; {@code fallback} if it has no value. */
    public boolean flag(@Nonnull String name, boolean fallback) {
        String value = options.get(name);
        return value == null || value.isEmpty() ? fallback : Boolean.parseBoolean(value);
    }
}
