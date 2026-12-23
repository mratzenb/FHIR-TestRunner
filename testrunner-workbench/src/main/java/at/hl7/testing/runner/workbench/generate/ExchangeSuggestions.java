package at.hl7.testing.runner.workbench.generate;

import at.hl7.testing.runner.core.engine.AssertionPreview;
import at.hl7.testing.runner.core.http.Exchange;
import at.hl7.testing.runner.core.http.FhirRequest;
import at.hl7.testing.runner.core.http.FhirResponse;
import at.hl7.testing.runner.core.http.HttpHeaders;
import at.hl7.testing.runner.core.model.Assertion;
import at.hl7.testing.runner.core.model.Body;
import at.hl7.testing.runner.core.model.Check;
import at.hl7.testing.runner.core.model.FhirVersion;
import at.hl7.testing.runner.core.model.HttpMethod;
import at.hl7.testing.runner.core.model.Operator;
import at.hl7.testing.runner.core.spi.FhirVersionSupport;
import at.hl7.testing.runner.workbench.generator.ExchangeData;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.Nonnull;
import jakarta.annotation.Nullable;

import java.net.URI;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * What the response of an exchange suggests an author could assert (ADR-0034): the status, the content type, the resource type,
 * the values of its elements, and an id to keep in a variable. Every suggestion is a check box; <b>none is on by default beyond
 * the status</b>. Each assertion comes with its <em>preview</em> – what the runner would decide about it on this very exchange
 * – decided by the engine's own evaluation ({@link AssertionPreview}), so a suggestion that would fail or be an error says so
 * before it is written into a TestScript.
 *
 * <p>The suggestions are a function of the exchange alone, so the generator can rebuild the chosen ones from their ids.
 */
final class ExchangeSuggestions {

    static final String STATUS = "status";
    static final String CONTENT_TYPE = "content-type";
    static final String RESOURCE_TYPE = "resource-type";
    static final String ID_VARIABLE = "id-variable";
    static final String VALUE = "value:";

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Set<String> SKIPPED = Set.of("resourceType", "id", "meta", "text", "contained", "extension",
            "modifierExtension");
    private static final int MAX_VALUES = 24;
    private static final int MAX_DEPTH = 5;

    private ExchangeSuggestions() {
    }

    /**
     * One suggestion.
     *
     * @param id        stable and a function of the exchange: {@code status}, {@code value:name[0].family}
     * @param label     what it says, in words
     * @param assertion the assertion, {@code null} for the variable
     * @param defaultOn whether it is chosen unless the author says otherwise: only the status
     */
    record Suggestion(String id, String label, Assertion assertion, boolean defaultOn) {

        boolean isVariable() {
            return assertion == null;
        }
    }

    /** The suggestions for an exchange, in the order they are shown. */
    static List<Suggestion> of(ExchangeData data) {
        List<Suggestion> suggestions = new ArrayList<>();
        suggestions.add(new Suggestion(STATUS, "The status is " + data.status(),
                Assertion.builder(new Check.ResponseCode(String.valueOf(data.status())))
                        .description("The status is " + data.status()).build(), true));
        data.responseHeader("Content-Type").ifPresent(contentType -> {
            String media = contentType.contains(";") ? contentType.substring(0, contentType.indexOf(';')).trim()
                    : contentType.trim();
            suggestions.add(new Suggestion(CONTENT_TYPE, "The content type is " + media,
                    Assertion.builder(new Check.ContentType(media)).description("The content type is " + media).build(),
                    false));
        });
        JsonNode body = json(data.responseBody());
        if (body != null && body.hasNonNull("resourceType")) {
            String type = body.get("resourceType").asText();
            suggestions.add(new Suggestion(RESOURCE_TYPE, "The body is a " + type,
                    Assertion.builder(new Check.Resource(type)).description("The body is a " + type).build(), false));
            List<String[]> leaves = new ArrayList<>();
            leaves(body, "", 0, leaves);
            for (String[] leaf : leaves) {
                suggestions.add(new Suggestion(VALUE + leaf[0], leaf[0] + " is " + shorten(leaf[1]),
                        Assertion.builder(new Check.Expression(leaf[0])).operator(Operator.EQUALS).value(leaf[1])
                                .description(leaf[0] + " is " + shorten(leaf[1])).build(), false));
            }
            if (body.hasNonNull("id")) {
                suggestions.add(new Suggestion(ID_VARIABLE, "Keep the id (" + body.get("id").asText() + ") in a variable",
                        null, false));
            }
        }
        return suggestions;
    }

    /** What the runner would decide about a suggestion on this exchange. */
    static AssertionPreview.Verdict preview(Suggestion suggestion, ExchangeData data, FhirVersion version,
                                            FhirVersionSupport support) {
        return AssertionPreview.of(version, support.fhirPath()).preview(suggestion.assertion(),
                AssertionPreview.Subject.of(exchange(data)));
    }

    /** The exchange as the engine sees one, rebuilt from the data; the server is a name that cannot exist. */
    static Exchange exchange(ExchangeData data) {
        URI uri;
        try {
            uri = URI.create("http://workbench.invalid/fhir/" + data.path().replace(" ", "%20"));
        } catch (IllegalArgumentException e) {
            uri = URI.create("http://workbench.invalid/fhir/");
        }
        HttpMethod method;
        try {
            method = HttpMethod.parse(data.method());
        } catch (IllegalArgumentException e) {
            method = HttpMethod.GET;
        }
        Map<String, List<String>> requestHeaders = data.requestHeaders();
        Body requestBody = data.requestBody() == null ? null : Body.of(data.requestBody(),
                data.requestHeader("Content-Type").orElse(null));
        FhirResponse response = FhirResponse.text(data.status(), "", "HTTP/1.1", HttpHeaders.of(data.responseHeaders()),
                data.responseBody());
        return new Exchange(data.requestId(), new FhirRequest(method, uri, HttpHeaders.of(requestHeaders), requestBody),
                response, Duration.ZERO);
    }

    private static JsonNode json(@Nullable String text) {
        if (text == null || !text.stripLeading().startsWith("{")) {
            return null;
        }
        try {
            return JSON.readTree(text);
        } catch (JsonProcessingException e) {
            return null;
        }
    }

    /** The scalar leaves of a resource as FHIRPath expressions, in document order; arrays are indexed. */
    private static void leaves(JsonNode node, String path, int depth, List<String[]> found) {
        if (found.size() >= MAX_VALUES || depth > MAX_DEPTH) {
            return;
        }
        if (node.isObject()) {
            for (Map.Entry<String, JsonNode> field : node.properties()) {
                if (depth == 0 && SKIPPED.contains(field.getKey()) || field.getKey().startsWith("_")) {
                    continue;
                }
                leaves(field.getValue(), path.isEmpty() ? field.getKey() : path + "." + field.getKey(), depth + 1, found);
            }
        } else if (node.isArray()) {
            for (int i = 0; i < node.size(); i++) {
                leaves(node.get(i), path + "[" + i + "]", depth + 1, found);
            }
        } else if (node.isValueNode() && !path.isEmpty() && found.size() < MAX_VALUES) {
            found.add(new String[]{path, node.asText()});
        }
    }

    private static String shorten(String text) {
        return text.length() > 40 ? text.substring(0, 40) + "…" : text;
    }
}
