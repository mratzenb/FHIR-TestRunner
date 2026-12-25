package at.hl7.testing.runner.core.http;

import at.hl7.testing.runner.core.config.HttpConfig;
import jakarta.annotation.Nonnull;

import java.io.IOException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Locale;
import java.util.Set;

/**
 * {@link HttpTransport} using the JDK's {@link HttpClient}. Thread-safe; one instance serves all TestScripts of a
 * run, including those running in parallel. The request timeout covers the whole exchange, up to the last byte of the
 * body ({@link TimeLimitedHttp}).
 */
public final class JdkHttpTransport implements HttpTransport, AutoCloseable {

    private static final Set<String> SET_BY_CLIENT = Set.of("connection", "content-length", "expect", "host", "upgrade");

    private final HttpClient client;
    private final HttpConfig config;

    public JdkHttpTransport(@Nonnull HttpConfig config) {
        this.config = config;
        HttpClient.Builder builder = HttpClient.newBuilder()
                .followRedirects(config.followRedirects() ? HttpClient.Redirect.NORMAL : HttpClient.Redirect.NEVER);
        if (config.connectTimeout().isPositive()) { // else the run is refused with all problems of its configuration
            builder.connectTimeout(config.connectTimeout());
        }
        this.client = builder.build();
    }

    /**
     * Whether the JDK client sets the header {@code name} itself and refuses to take it from the caller, e.g.
     * {@code Host}. The runner does not send such a header of a TestScript or a configuration, and says so.
     */
    public static boolean isSetByClient(@Nonnull String name) {
        return SET_BY_CLIENT.contains(name.toLowerCase(Locale.ROOT));
    }

    @Override
    @Nonnull
    public FhirResponse send(@Nonnull FhirRequest request) throws IOException {
        HttpRequest.BodyPublisher body = request.body() == null
                ? HttpRequest.BodyPublishers.noBody()
                : HttpRequest.BodyPublishers.ofByteArray(request.body().bytes());
        HttpRequest.Builder builder = HttpRequest.newBuilder(request.uri())
                .method(request.method().name(), body);
        request.headers().asMap().forEach((name, values) -> {
            if (!isSetByClient(name)) {
                values.forEach(value -> builder.header(name, value));
            }
        });
        try {
            // bytes, not text: a Binary in its native content type (a PDF, an image) must arrive unchanged
            HttpResponse<byte[]> response = TimeLimitedHttp.send(client, builder.build(),
                    HttpResponse.BodyHandlers.ofByteArray(), config.requestTimeout());
            String version = response.version() == HttpClient.Version.HTTP_2 ? "HTTP/2" : "HTTP/1.1";
            return FhirResponse.of(response.statusCode(), ReasonPhrases.of(response.statusCode()), version,
                    HttpHeaders.of(response.headers().map()), response.body());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Interrupted while waiting for " + request.method() + " " + request.uri(), e);
        }
    }

    @Override
    public void close() {
        client.close();
    }
}
