package at.hl7.testing.runner.core.http;

import at.hl7.testing.runner.core.config.HttpConfig;
import at.hl7.testing.runner.core.model.HttpMethod;
import at.hl7.testing.runner.testsupport.InMemoryFhirServer;
import at.hl7.testing.runner.testsupport.StallingServer;
import org.junit.jupiter.api.Test;

import java.net.ConnectException;
import java.net.URI;
import java.net.http.HttpTimeoutException;
import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

/** The request timeout covers the whole exchange, up to the last byte of the body; it gives up the connection. */
class JdkHttpTransportTest {

    private static final Duration LIMIT = Duration.ofMillis(300);
    /** Far above the limit, far below what a stalled response would take. */
    private static final Duration PATIENCE = Duration.ofSeconds(10);

    @Test
    void aResponseThatStallsInItsBodyEndsWithTheRequestTimeout() throws Exception {
        try (StallingServer server = StallingServer.start()) {
            assertTimeoutPreemptively(PATIENCE, () -> {
                try (JdkHttpTransport transport = transport()) {
                    assertThatThrownBy(() -> transport.send(get(server.url() + "/Patient/1")))
                            .isInstanceOf(HttpTimeoutException.class)
                            .hasMessage("no complete response within 0.3s");
                    assertThat(server.clientDisconnects(PATIENCE)).as("the connection is given up").isTrue();
                }
            });
        }
    }

    @Test
    void aServerThatDoesNotAnswerAtAllEndsWithTheRequestTimeout() {
        try (InMemoryFhirServer server = InMemoryFhirServer.start("4.0.1"); JdkHttpTransport transport = transport()) {
            server.delay(Duration.ofSeconds(2));
            assertThatThrownBy(() -> transport.send(get(server.baseUrl() + "/metadata")))
                    .isInstanceOf(HttpTimeoutException.class);
        }
    }

    @Test
    void anotherFailureKeepsItsType() {
        String url;
        try (StallingServer closed = StallingServer.start()) {
            url = closed.url().toString();
        }
        try (JdkHttpTransport transport = transport()) {
            assertThatThrownBy(() -> transport.send(get(url))).isInstanceOf(ConnectException.class);
        }
    }

    private static JdkHttpTransport transport() {
        return new JdkHttpTransport(new HttpConfig(null, LIMIT, null));
    }

    private static FhirRequest get(String url) {
        return new FhirRequest(HttpMethod.GET, URI.create(url), null, null);
    }
}
