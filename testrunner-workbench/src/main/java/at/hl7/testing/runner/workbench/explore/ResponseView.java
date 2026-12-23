package at.hl7.testing.runner.workbench.explore;

import jakarta.annotation.Nonnull;

import java.util.List;

/**
 * The response as it was received.
 *
 * @param status      the HTTP status
 * @param reason      the reason phrase, may be empty
 * @param httpVersion e.g. {@code HTTP/1.1}
 * @param headers     the headers, sorted by name, credentials masked
 * @param body        the body
 */
public record ResponseView(int status, @Nonnull String reason, @Nonnull String httpVersion,
                           @Nonnull List<HeaderView> headers, @Nonnull BodyView body) {

    public ResponseView {
        headers = List.copyOf(headers);
    }
}
