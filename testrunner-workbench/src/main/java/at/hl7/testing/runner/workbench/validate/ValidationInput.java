package at.hl7.testing.runner.workbench.validate;

import at.hl7.testing.runner.core.model.FhirVersion;
import jakarta.annotation.Nonnull;
import jakarta.annotation.Nullable;

/**
 * What to validate.
 *
 * @param text        the resource as text, JSON or XML
 * @param version     the FHIR version of the resource
 * @param profile     the canonical URL of the profile, {@code null} to validate against the base specification
 * @param suite       the suite whose IGs and profiles folder the validation uses, {@code null} for none
 * @param validatorId the validator to use, {@code null} to let the workbench route by version and IGs
 */
public record ValidationInput(@Nonnull String text, @Nonnull FhirVersion version, @Nullable String profile,
                              @Nullable String suite, @Nullable String validatorId) {
}
