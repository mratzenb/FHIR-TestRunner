package at.hl7.testing.runner.validation.cli;

import at.hl7.testing.runner.core.config.ValidationConfig;
import at.hl7.testing.runner.core.config.ValidatorMode;
import at.hl7.testing.runner.core.spi.ProfileValidator;
import jakarta.annotation.Nonnull;

import java.util.List;

/**
 * Creates the HL7 validator adapter for a {@link ValidationConfig}, by {@code testrunner.validation.mode}.
 * A validator in server mode holds processes: close it ({@link AutoCloseable}) when done; Spring does so itself. An
 * attached validator is only a client, closing it leaves the server running.
 */
public final class ProfileValidators {

    private ProfileValidators() {
    }

    @Nonnull
    public static ProfileValidator create(@Nonnull ValidationConfig config) {
        if (!config.enabled()) {
            return ProfileValidator.DISABLED;
        }
        return switch (config.mode()) {
            case PROCESS -> new ValidatorCliProfileValidator(config);
            case SERVER -> new ValidatorServerProfileValidator(config);
            case ATTACH -> new ValidatorAttachedProfileValidator(config);
        };
    }

    /** Problems that keep the validator from running, e.g. a missing jar; empty if it looks usable. */
    @Nonnull
    public static List<String> problems(@Nonnull ValidationConfig config) {
        if (!config.enabled()) {
            return List.of();
        }
        return config.mode() == ValidatorMode.ATTACH ? ValidatorAttachedProfileValidator.problems(config)
                : ValidatorArguments.problems(config);
    }
}
