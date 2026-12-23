package at.hl7.testing.runner.workbench.validate;

import jakarta.annotation.Nonnull;
import jakarta.annotation.Nullable;

import java.util.List;

/**
 * What a validation said, in one of three states (ADR-0035) that are never mixed up: {@code valid}, {@code invalid} (with the
 * issues) and {@code not-validated} (with the reason: no validator for this version, none that has the suite's IGs, a profile
 * no IG of the suite defines, unreachable, disabled, timed out). <em>Not validated</em> is never shown, counted or saved as
 * <em>valid</em>.
 *
 * @param state     {@code valid}, {@code invalid} or {@code not-validated}
 * @param version   the FHIR version it was validated as
 * @param profile   the canonical URL of the profile, {@code null} for the base specification
 * @param validator the id of the validator that answered, {@code null} if none did
 * @param igs       what the validator was told to load besides the suite's profiles folder
 * @param issues    the issues, errors first; empty for {@code not-validated}
 * @param reason    why nothing was validated, for {@code not-validated}
 * @param warnings  things to know about how it was validated, e.g. that a validator trusted its declaration
 */
public record ValidationView(@Nonnull String state, @Nonnull String version, @Nullable String profile,
                             @Nullable String validator, @Nonnull List<String> igs, @Nonnull List<IssueView> issues,
                             @Nullable String reason, @Nonnull List<String> warnings) {

    public static final String VALID = "valid";
    public static final String INVALID = "invalid";
    public static final String NOT_VALIDATED = "not-validated";

    public ValidationView {
        igs = List.copyOf(igs);
        issues = List.copyOf(issues);
        warnings = List.copyOf(warnings);
    }

    /** Nothing was validated, for this reason. */
    @Nonnull
    public static ValidationView notValidated(@Nonnull String version, @Nullable String profile,
                                              @Nonnull List<String> igs, @Nonnull String reason) {
        return new ValidationView(NOT_VALIDATED, version, profile, null, igs, List.of(), reason, List.of());
    }

    public boolean isValid() {
        return VALID.equals(state);
    }

    public boolean isInvalid() {
        return INVALID.equals(state);
    }

    public boolean isNotValidated() {
        return NOT_VALIDATED.equals(state);
    }
}
