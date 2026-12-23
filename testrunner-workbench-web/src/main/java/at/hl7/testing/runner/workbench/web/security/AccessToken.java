package at.hl7.testing.runner.workbench.web.security;

import jakarta.annotation.Nonnull;
import jakarta.annotation.Nullable;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;

/**
 * The access token of this start (ADR-0031): random and new at every start unless {@code workbench.token} fixes it. It
 * protects against other users of the machine and against web pages that guess the port.
 */
public final class AccessToken {

    private final String value;

    private AccessToken(String value) {
        this.value = value;
    }

    /**
     * The token that was configured, else a new random one (256 bits).
     *
     * @throws IllegalArgumentException if the configured token is too short or has characters that do not belong in a cookie
     */
    @Nonnull
    public static AccessToken of(@Nullable String configured) {
        if (configured != null && !configured.isBlank()) {
            if (!configured.trim().matches("[A-Za-z0-9._~-]{8,}")) {
                throw new IllegalArgumentException("workbench.token must be at least 8 characters of letters, digits,"
                        + " '.', '_', '~' and '-': it is a cookie value and part of a link");
            }
            return new AccessToken(configured.trim());
        }
        byte[] bytes = new byte[32];
        new SecureRandom().nextBytes(bytes);
        return new AccessToken(Base64.getUrlEncoder().withoutPadding().encodeToString(bytes));
    }

    /** The token, for the link printed at start; it is never logged anywhere else. */
    @Nonnull
    public String value() {
        return value;
    }

    /** Whether {@code presented} is the token, compared in constant time. */
    public boolean matches(@Nullable String presented) {
        return presented != null && MessageDigest.isEqual(presented.getBytes(StandardCharsets.UTF_8),
                value.getBytes(StandardCharsets.UTF_8));
    }

    /** Never the token. */
    @Override
    @Nonnull
    public String toString() {
        return "AccessToken[***]";
    }
}
