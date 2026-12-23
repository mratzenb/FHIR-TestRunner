package at.hl7.testing.runner.workbench.generator;

import at.hl7.testing.runner.core.model.FhirVersion;
import jakarta.annotation.Nonnull;

import java.util.List;
import java.util.Set;

/**
 * What a generator is, as the workbench shows it and decides whether to offer it (ADR-0037).
 *
 * @param id            a stable id: lower case letters, digits and {@code -}
 * @param label         a short name for lists
 * @param description   what it generates from what, in a sentence or two
 * @param version       the version of the generator, kept with every draft it makes
 * @param accepts       the kinds of target it takes
 * @param versions      the FHIR versions it can generate for
 * @param options       the options it declares
 * @param deterministic whether the same request gives the same result; a generator that is not is no less welcome – the
 *                      saved file is the record
 * @param local         whether it works on this machine only; one that does not (a hosted service, a language model) is
 *                      off until the user turns it on
 */
public record GeneratorInfo(@Nonnull String id, @Nonnull String label, @Nonnull String description,
                            @Nonnull String version, @Nonnull Set<TargetKind> accepts,
                            @Nonnull Set<FhirVersion> versions, @Nonnull List<GeneratorOption> options,
                            boolean deterministic, boolean local) {

    public GeneratorInfo {
        accepts = Set.copyOf(accepts);
        versions = Set.copyOf(versions);
        options = List.copyOf(options);
    }
}
