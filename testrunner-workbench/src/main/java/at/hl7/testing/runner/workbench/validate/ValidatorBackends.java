package at.hl7.testing.runner.workbench.validate;

import at.hl7.testing.runner.core.config.AttachConfig;
import at.hl7.testing.runner.core.config.ValidationConfig;
import at.hl7.testing.runner.core.config.ValidatorMode;
import at.hl7.testing.runner.core.spi.ProfileValidator;
import at.hl7.testing.runner.core.spi.ValidatorUnavailableException;
import at.hl7.testing.runner.validation.cli.ProfileValidators;
import at.hl7.testing.runner.validation.cli.ValidatorAttachedProfileValidator;
import at.hl7.testing.runner.workbench.workspace.ValidatorProfile;
import jakarta.annotation.Nonnull;

import java.net.URI;
import java.util.List;

/**
 * Where the validators come from: the managed one of the workbench's settings, and one adapter per attached profile. A
 * seam for tests; {@link #of(ValidationConfig)} is the real thing, built on the runner's own adapters ({@code
 * ProfileValidators}, {@code ValidatorAttachedProfileValidator}) – the workbench reimplements no validation.
 */
public interface ValidatorBackends extends AutoCloseable {

    /** Whether the settings configure a managed validator: a jar is named, and the mode is not {@code attach}. */
    boolean managedConfigured();

    /** What keeps the managed validator from running now (no jar, a jar that is not there, no java); empty if none. */
    @Nonnull
    List<String> managedProblems();

    /**
     * The managed validator, started on first use and stopped by {@link #close()}.
     *
     * @throws ValidatorUnavailableException if it is not configured
     */
    @Nonnull
    ProfileValidator managed();

    /** A validator for an attached profile; if it is {@link AutoCloseable} the caller closes it after use. */
    @Nonnull
    ProfileValidator attached(@Nonnull ValidatorProfile profile);

    /** Stops what was started. */
    @Override
    void close();

    /** The backends of the workbench's settings; {@code validation.mode} is {@code process} or {@code server}. */
    @Nonnull
    static ValidatorBackends of(@Nonnull ValidationConfig config) {
        return new ValidatorBackends() {

            private ProfileValidator managed;

            @Override
            public boolean managedConfigured() {
                return config.enabled() && config.mode() != ValidatorMode.ATTACH && config.validatorJar() != null;
            }

            @Override
            public List<String> managedProblems() {
                if (!config.enabled()) {
                    return List.of("Validation is switched off (workbench.validation.enabled=false)");
                }
                if (config.mode() == ValidatorMode.ATTACH) {
                    return List.of("workbench.validation.mode is attach: attach validators are added as validator"
                            + " profiles; the managed validator needs the mode process or server");
                }
                return ProfileValidators.problems(config);
            }

            @Override
            public synchronized ProfileValidator managed() {
                if (!managedConfigured()) {
                    throw new ValidatorUnavailableException("No managed validator is configured: set"
                            + " workbench.validation.validator-jar to validator_cli.jar");
                }
                if (managed == null) {
                    managed = ProfileValidators.create(config);
                }
                return managed;
            }

            @Override
            public ProfileValidator attached(ValidatorProfile profile) {
                AttachConfig attach = new AttachConfig(profile.url() == null ? null : URI.create(profile.url()),
                        profile.fhirVersion(), profile.igs(), profile.allowRemote());
                return new ValidatorAttachedProfileValidator(config.withMode(ValidatorMode.ATTACH).withAttach(attach));
            }

            @Override
            public synchronized void close() {
                if (managed instanceof AutoCloseable closeable) {
                    try {
                        closeable.close();
                    } catch (Exception e) {
                        throw new IllegalStateException("Stopping the managed validator failed: " + e.getMessage(), e);
                    }
                }
                managed = null;
            }
        };
    }
}
