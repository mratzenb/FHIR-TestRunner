package at.hl7.testing.runner.core.http;

import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

class HttpHeadersTest {

    private final HttpHeaders headers = HttpHeaders.of(Map.of(
            "Authorization", List.of("Bearer abc.def"),
            "x-api-key", List.of("secret"),
            "Accept", List.of("application/fhir+json")));

    /** So that the request.http files of two runs can be compared. */
    @Test
    void theOrderIsKeptInEveryCopy() {
        List<String> names = List.of("Prefer", "Accept", "X-Trace", "Content-Type", "If-Match", "Cookie", "Authorization", "B");
        Map<String, List<String>> fields = new LinkedHashMap<>();
        names.forEach(name -> fields.put(name, List.of("v")));

        HttpHeaders ordered = HttpHeaders.of(fields);

        assertThat(ordered.asMap().keySet()).containsExactlyElementsOf(names);
        assertThat(ordered.redacted(List.of("Cookie")).asMap().keySet()).containsExactlyElementsOf(names);
        assertThat(ordered.with("Last", "v").asMap().keySet()).startsWith("Prefer", "Accept", "X-Trace").endsWith("B", "Last");
    }

    @Test
    void theFieldsCannotBeChanged() {
        assertThatExceptionOfType(UnsupportedOperationException.class)
                .isThrownBy(() -> headers.asMap().put("X", List.of("v")));
        assertThatExceptionOfType(UnsupportedOperationException.class)
                .isThrownBy(() -> headers.asMap().get("Accept").add("v"));
    }

    @Test
    void redactedMasksTheValuesOfTheNamedFieldsAndKeepsTheAuthenticationScheme() {
        HttpHeaders redacted = headers.redacted(List.of("authorization", "X-API-KEY"));

        assertThat(redacted.first("Authorization")).contains("Bearer ***");
        assertThat(redacted.first("X-Api-Key")).contains("***");
        assertThat(redacted.first("Accept")).contains("application/fhir+json");
    }

    @Test
    void redactedLeavesTheOriginalAlone() {
        headers.redacted(List.of("Authorization"));

        assertThat(headers.first("Authorization")).contains("Bearer abc.def");
    }

    @Test
    void redactedWithNoNamesIsTheSameHeaders() {
        assertThat(headers.redacted(List.of())).isSameAs(headers);
    }
}
