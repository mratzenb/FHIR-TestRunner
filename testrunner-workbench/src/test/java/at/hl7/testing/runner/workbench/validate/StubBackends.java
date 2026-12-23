package at.hl7.testing.runner.workbench.validate;

import at.hl7.testing.runner.core.spi.ProfileValidator;
import at.hl7.testing.runner.core.spi.ValidationRequest;
import at.hl7.testing.runner.core.spi.ValidationResult;
import at.hl7.testing.runner.core.spi.ValidatorUnavailableException;
import at.hl7.testing.runner.workbench.workspace.ValidatorProfile;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;

/**
 * Validators for the tests of the services: what each one answers is a function of the request, and every request is kept.
 * The default answers as a validator should – a TestScript without a {@code status} is invalid – so that the negative
 * control of a validator passes; a test replaces it to make a validator that says what the test needs.
 */
public final class StubBackends implements ValidatorBackends {

    public static final ValidationResult.Issue MISSING_STATUS = new ValidationResult.Issue(ValidationResult.Severity.ERROR,
            "TestScript.status", "minimum required = 1, but only found 0", 3, 7);

    /** What a validator does with a request. */
    public interface Behaviour extends Function<ValidationRequest, ValidationResult> {
    }

    public static final Behaviour STRICT = request -> {
        String text = request.resource().text();
        boolean testScript = text.contains("\"resourceType\":\"TestScript\"") || text.contains("\"resourceType\": \"TestScript\"");
        return testScript && !text.contains("\"status\"") ? new ValidationResult(List.of(MISSING_STATUS))
                : new ValidationResult(List.of());
    };

    public final List<ValidationRequest> requests = new CopyOnWriteArrayList<>();
    public final Map<String, Behaviour> attached = new ConcurrentHashMap<>();
    public volatile Behaviour managed = STRICT;
    public volatile boolean managedConfigured;
    public volatile int started;

    public StubBackends withManaged() {
        managedConfigured = true;
        return this;
    }

    @Override
    public boolean managedConfigured() {
        return managedConfigured;
    }

    @Override
    public List<String> managedProblems() {
        return managedConfigured ? List.of() : List.of("workbench.validation.validator-jar is not set");
    }

    @Override
    public ProfileValidator managed() {
        if (!managedConfigured) {
            throw new ValidatorUnavailableException("No managed validator is configured");
        }
        return of(managed);
    }

    @Override
    public ProfileValidator attached(ValidatorProfile profile) {
        Behaviour behaviour = attached.get(profile.id());
        if (behaviour == null) {
            throw new ValidatorUnavailableException("The validator at " + profile.url() + " cannot be reached");
        }
        return of(behaviour);
    }

    @Override
    public void close() {
        // nothing was started
    }

    private ProfileValidator of(Behaviour behaviour) {
        started++;
        return new ProfileValidator() {
            @Override
            public boolean isEnabled() {
                return true;
            }

            @Override
            public ValidationResult validate(ValidationRequest request) {
                requests.add(request);
                return behaviour.apply(request);
            }
        };
    }
}
