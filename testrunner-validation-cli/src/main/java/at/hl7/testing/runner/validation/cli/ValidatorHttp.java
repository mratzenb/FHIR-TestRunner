package at.hl7.testing.runner.validation.cli;

import at.hl7.testing.runner.core.http.TimeLimitedHttp;
import at.hl7.testing.runner.core.spi.ValidationRequest;
import at.hl7.testing.runner.core.spi.ValidationResult;
import at.hl7.testing.runner.core.spi.ValidatorUnavailableException;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

/**
 * The protocol of {@code validator_cli.jar server}, which the managed server ({@link ValidatorServer}) and an attached
 * one ({@link ValidatorAttachedProfileValidator}) both speak: {@code POST /validateResource[?profile=<canonical>]} with
 * the resource, answered with an OperationOutcome.
 */
final class ValidatorHttp {

    private ValidatorHttp() {
    }

    /**
     * Asks the server at {@code base} to validate {@code request} and waits for its complete answer.
     *
     * @throws java.net.http.HttpTimeoutException if it is not complete within {@code timeout}
     */
    static HttpResponse<String> send(HttpClient http, URI base, ValidationRequest request, Duration timeout)
            throws IOException, InterruptedException {
        return TimeLimitedHttp.send(http, request(base, request),
                HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8), timeout);
    }

    private static HttpRequest request(URI base, ValidationRequest request) {
        String path = "/validateResource";
        if (request.profile() != null) {
            path += "?profile=" + URLEncoder.encode(request.profile(), StandardCharsets.UTF_8);
        }
        return HttpRequest.newBuilder(base.resolve(path))
                .header("Content-Type", request.resource().format().fhirMimeType())
                .header("Accept", "application/fhir+json")
                .POST(HttpRequest.BodyPublishers.ofString(request.resource().text(), StandardCharsets.UTF_8))
                .build();
    }

    /**
     * What the server answered: the validation, if it answered {@code 200} with an OperationOutcome.
     *
     * @param server what to call the server in a message
     * @throws ValidatorUnavailableException if the server answered anything else: nothing was validated
     */
    static ValidationResult result(HttpResponse<String> response, String server) {
        if (response.statusCode() != 200) {
            throw new ValidatorUnavailableException("The " + server + " could not validate the resource (HTTP "
                    + response.statusCode() + "): " + describe(response.body()));
        }
        return OperationOutcomeReader.read(response.body());
    }

    private static String describe(String body) {
        try {
            String issues = ValidationResult.describe(OperationOutcomeReader.read(body).issues());
            return issues.isEmpty() ? body : issues;
        } catch (ValidatorUnavailableException e) {
            return body.length() > 500 ? body.substring(0, 500) + "..." : body;
        }
    }
}
