package at.hl7.testing.runner.workbench.explore;

import at.hl7.testing.runner.core.model.FhirVersion;
import at.hl7.testing.runner.workbench.common.WorkbenchException;
import at.hl7.testing.runner.workbench.generator.ExchangeData;
import at.hl7.testing.runner.workbench.validate.ValidationInput;
import at.hl7.testing.runner.workbench.validate.ValidationView;
import at.hl7.testing.runner.workbench.validate.Validators;
import jakarta.annotation.Nonnull;

import java.util.Locale;

/**
 * Validates the body of an exchange of the explorer: a response against the base specification, or against a profile of an IG
 * of a suite – the one the author is testing the server against (ADR-0035, ADR-0036). The same port and the same request a run
 * builds, so what the explorer says <em>valid</em> about is what {@code validateProfileId} would say.
 */
public final class ExchangeValidator {

    private final Explorer explorer;
    private final Validators validators;

    public ExchangeValidator(@Nonnull Explorer explorer, @Nonnull Validators validators) {
        this.explorer = explorer;
        this.validators = validators;
    }

    /**
     * @throws WorkbenchException {@code not-found} for an exchange that is not in this session or a suite or validator that
     *                            does not exist, {@code validation} if the exchange has no such body
     */
    @Nonnull
    public ValidationView validate(@Nonnull String exchangeId, @Nonnull ValidateExchange request) {
        ExchangeData data = explorer.exchangeData(exchangeId);
        String target = request.target() == null || request.target().isBlank() ? "response" : request.target().trim();
        String text = switch (target.toLowerCase(Locale.ROOT)) {
            case "response" -> data.responseBody();
            case "request" -> data.requestBody();
            default -> throw WorkbenchException.invalid("The target is 'response' or 'request', not '" + target + "'");
        };
        if (text == null || text.isBlank()) {
            throw WorkbenchException.invalid("The exchange " + exchangeId + " has no " + target.toLowerCase(Locale.ROOT)
                    + " body to validate");
        }
        FhirVersion version = explorer.versionOf(exchangeId, request.version());
        return validators.validate(new ValidationInput(text, version, request.profile(), request.suite(),
                request.validatorId()));
    }
}
