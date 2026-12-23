package at.hl7.testing.runner.workbench.validate;

import jakarta.annotation.Nonnull;

import java.util.List;

/**
 * Whether a validator proves that it validates (ADR-0035): it is sent a small TestScript of the version that must come back
 * valid, and one without the elements the specification requires that must come back <em>invalid</em> – the negative control
 * of ADR-0006, for an attached validator the only way to know what it really is. Only then it is {@code ready}. That proves
 * the base specification; what it proves for the profiles of an IG is not decided (ADR-0035, open point), so a profile
 * validation is shown as validated against the IGs, not as proven.
 *
 * @param id       the validator
 * @param ready    whether every version checked passed
 * @param versions one entry per FHIR version checked
 * @param problems what is wrong, if it is not ready
 */
public record ValidatorCheck(@Nonnull String id, boolean ready, @Nonnull List<VersionCheck> versions,
                             @Nonnull List<String> problems) {

    public ValidatorCheck {
        versions = List.copyOf(versions);
        problems = List.copyOf(problems);
    }

    /**
     * The control for one FHIR version.
     *
     * @param version  the version
     * @param valid    what the validator said about the valid TestScript
     * @param invalid  what it said about the invalid one
     * @param ready    whether the first was valid and the second invalid
     */
    public record VersionCheck(@Nonnull String version, @Nonnull ValidationView valid, @Nonnull ValidationView invalid,
                               boolean ready) {
    }
}
