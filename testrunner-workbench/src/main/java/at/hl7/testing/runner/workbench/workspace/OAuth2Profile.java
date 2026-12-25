package at.hl7.testing.runner.workbench.workspace;

import jakarta.annotation.Nonnull;
import jakarta.annotation.Nullable;

import java.util.Locale;

/**
 * How a server profile gets an access token with the OAuth 2.0 client credentials grant. The client secret is never a
 * value: it is a reference to an environment variable ({@code ${FHIR_CLIENT_SECRET}}), which is resolved when a request
 * is sent (ADR-0032).
 *
 * @param tokenUrl             the token endpoint
 * @param clientId             the client id, a plain value or a reference
 * @param clientSecret         a reference to the environment variable that holds the secret
 * @param scope                the requested scopes, space separated; none if absent
 * @param clientAuthentication {@code BASIC} (default) or {@code POST}
 */
public record OAuth2Profile(@Nonnull String tokenUrl, @Nonnull String clientId, @Nonnull String clientSecret,
                            @Nullable String scope, @Nonnull String clientAuthentication) {

    public OAuth2Profile(@Nonnull String tokenUrl, @Nonnull String clientId, @Nonnull String clientSecret,
                         @Nullable String scope, @Nullable String clientAuthentication) {
        this.tokenUrl = tokenUrl;
        this.clientId = clientId;
        this.clientSecret = clientSecret;
        this.scope = scope == null || scope.isBlank() ? null : scope.trim();
        this.clientAuthentication = clientAuthentication == null || clientAuthentication.isBlank() ? "BASIC"
                : clientAuthentication.trim().toUpperCase(Locale.ROOT);
    }
}
