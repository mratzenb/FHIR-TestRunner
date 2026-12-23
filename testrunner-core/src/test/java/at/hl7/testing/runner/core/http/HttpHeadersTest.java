package at.hl7.testing.runner.core.http;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class HttpHeadersTest {

    private final HttpHeaders headers = HttpHeaders.of(Map.of(
            "Authorization", List.of("Bearer abc.def"),
            "x-api-key", List.of("secret"),
            "Accept", List.of("application/fhir+json")));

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
