package at.hl7.testing.runner.workbench.generate;

import jakarta.annotation.Nonnull;
import jakarta.annotation.Nullable;

import java.util.List;

/**
 * A generator of the workbench or of an adapter on the class path (ADR-0037): what it accepts, what it asks, and whether it can
 * be used now.
 *
 * @param id            the id
 * @param label         a short name
 * @param description   what it generates from what
 * @param version       its version, kept with every draft it makes
 * @param accepts       the kinds of target it takes: {@code profile}, {@code resource-type}, {@code capability-statement},
 *                      {@code server}, {@code exchange}
 * @param versions      the FHIR versions it generates for, that have a module here
 * @param options       what it asks
 * @param deterministic whether the same request gives the same result
 * @param local         whether it works on this machine only
 * @param enabled       whether it can be used: a generator that is not local is off until it is turned on, and one whose
 *                      settings cannot be used is not offered
 * @param builtIn       whether it is one of the workbench's own
 * @param problem       why it is not enabled
 */
public record GeneratorView(@Nonnull String id, @Nonnull String label, @Nonnull String description,
                            @Nonnull String version, @Nonnull List<String> accepts, @Nonnull List<String> versions,
                            @Nonnull List<OptionView> options, boolean deterministic, boolean local, boolean enabled,
                            boolean builtIn, @Nullable String problem) {

    public GeneratorView {
        accepts = List.copyOf(accepts);
        versions = List.copyOf(versions);
        options = List.copyOf(options);
    }
}
