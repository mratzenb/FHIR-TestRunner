package at.hl7.testing.runner.workbench.generator;

import jakarta.annotation.Nonnull;
import jakarta.annotation.Nullable;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * An exchange the author chose, as data: what was sent and what came back. It names **no server and no credential**: the
 * path is relative to the server's base, and only the headers that say what the content is are passed on, with every
 * secret masked (ADR-0031, ADR-0037).
 *
 * @param requestId       the id the explorer gave it, e.g. {@code REQ-0003}; for provenance
 * @param method          the HTTP method
 * @param path            the request path and query relative to the server's base, e.g. {@code Patient/123}
 * @param requestHeaders  the request headers that describe content ({@code Accept}, {@code Content-Type}, …)
 * @param requestBody     the request body as text, {@code null} for none
 * @param status          the HTTP status of the response
 * @param responseHeaders the response headers
 * @param responseBody    the response body as text, {@code null} for none
 */
public record ExchangeData(@Nonnull String requestId, @Nonnull String method, @Nonnull String path,
                           @Nonnull Map<String, List<String>> requestHeaders, @Nullable String requestBody, int status,
                           @Nonnull Map<String, List<String>> responseHeaders, @Nullable String responseBody) {

    public ExchangeData {
        requestHeaders = copy(requestHeaders);
        responseHeaders = copy(responseHeaders);
    }

    /** The first value of a response header, any case. */
    @Nonnull
    public Optional<String> responseHeader(@Nonnull String name) {
        return first(responseHeaders, name);
    }

    /** The first value of a request header, any case. */
    @Nonnull
    public Optional<String> requestHeader(@Nonnull String name) {
        return first(requestHeaders, name);
    }

    private static Optional<String> first(Map<String, List<String>> headers, String name) {
        return headers.entrySet().stream().filter(h -> h.getKey().equalsIgnoreCase(name) && !h.getValue().isEmpty())
                .map(h -> h.getValue().getFirst()).findFirst();
    }

    private static Map<String, List<String>> copy(Map<String, List<String>> headers) {
        Map<String, List<String>> copy = new LinkedHashMap<>();
        headers.forEach((name, values) -> copy.put(name, List.copyOf(values)));
        return Collections.unmodifiableMap(copy);
    }
}
