package at.hl7.testing.runner.workbench.explore;

import jakarta.annotation.Nonnull;

import java.util.List;

/**
 * The request as it was sent: with the headers of the server profile and the access token, which a person did not type.
 *
 * @param headers the headers, sorted by name, credentials masked
 * @param body    the body
 */
public record RequestView(@Nonnull List<HeaderView> headers, @Nonnull BodyView body) {

    public RequestView {
        headers = List.copyOf(headers);
    }
}
