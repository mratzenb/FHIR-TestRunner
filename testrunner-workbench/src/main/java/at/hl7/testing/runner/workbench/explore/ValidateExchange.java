package at.hl7.testing.runner.workbench.explore;

import jakarta.annotation.Nullable;

/**
 * What of an exchange to validate, and against what (ADR-0030, ADR-0035).
 *
 * @param target      {@code response} (default) or {@code request}: whose body is validated
 * @param suite       the suite whose IGs and profiles folder the validation uses; none for the base specification only
 * @param profile     the canonical URL of a profile of an IG of the suite; none to validate against the base specification
 * @param validatorId the validator to use; the workbench routes by version and IGs if absent
 * @param version     {@code R4} or {@code R5}; the version of the exchange's server, else the newest, if absent
 */
public record ValidateExchange(@Nullable String target, @Nullable String suite, @Nullable String profile,
                               @Nullable String validatorId, @Nullable String version) {
}
