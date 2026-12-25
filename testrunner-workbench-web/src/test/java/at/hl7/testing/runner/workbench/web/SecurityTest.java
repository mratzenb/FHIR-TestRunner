package at.hl7.testing.runner.workbench.web;

import at.hl7.testing.runner.workbench.web.security.AccessToken;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The rules of ADR-0031, one test each: the token, {@code Host}, {@code Origin}, no CORS, the headers of a response, a
 * secret in a response, a page with a nonce. Real HTTP; {@code Host} and {@code Origin} by hand on a socket.
 */
class SecurityTest extends WebTestSupport {

    // ---- the access token

    @Test
    void withoutTheTokenAnApiCallIsAProblemOfTypeUnauthorized() {
        Response response = raw("GET", "/api/v1/servers", Map.of());

        assertThat(response.status()).isEqualTo(401);
        assertThat(response.header("Content-Type")).startsWith("application/problem+json");
        assertThat(response.json().get("type").asText()).isEqualTo("urn:testrunner:problem:unauthorized");
        assertThat(response.body()).doesNotContain(TOKEN);
    }

    @Test
    void aWrongTokenInTheCookieOrTheLinkIsRefused() {
        assertThat(raw("GET", "/api/v1/servers", Map.of("Cookie", "workbench-token=wrong-token-0000")).status())
                .isEqualTo(401);
        assertThat(raw("GET", "/api/v1/servers", Map.of("Cookie", "workbench-token=" + TOKEN + "x")).status())
                .isEqualTo(401);
        assertThat(raw("GET", "/?token=wrong-token-0000", Map.of()).status()).isEqualTo(401);
    }

    @Test
    void theTokenInTheCookieIsAccepted() {
        assertThat(get("/api/v1/servers").status()).isEqualTo(200);
    }

    @Test
    void theLinkSetsAnHttpOnlySameSiteStrictCookieAndRedirectsWithoutTheTokenInTheAddress() {
        Response response = raw("GET", "/api/v1/workbench?token=" + TOKEN + "&keep=1", Map.of());

        assertThat(response.status()).isEqualTo(302);
        assertThat(response.header("Location")).isEqualTo("/api/v1/workbench?keep=1");
        assertThat(response.header("Set-Cookie")).isEqualTo("workbench-token=" + TOKEN
                + "; Path=/; HttpOnly; SameSite=Strict");
    }

    @Test
    void theTokenOfALinkIsOnlyHonouredForAGet() {
        Response response = raw("POST", "/api/v1/servers?token=" + TOKEN, Map.of(), "{}");

        assertThat(response.status()).isEqualTo(401);
        assertThat(response.header("Set-Cookie")).isNull();
    }

    @Test
    void aConfiguredTokenIsCheckedForLengthAndCharactersAndNeverPrinted() {
        assertThat(AccessToken.of(null).value()).hasSize(43).matches("[A-Za-z0-9_-]+");
        assertThat(AccessToken.of(null).value()).isNotEqualTo(AccessToken.of(null).value());
        assertThat(AccessToken.of("my-fixed-token-1").value()).isEqualTo("my-fixed-token-1");
        assertThatThrownBy(() -> AccessToken.of("short")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> AccessToken.of("has;semicolon-in-it")).isInstanceOf(IllegalArgumentException.class);
        assertThat(AccessToken.of("my-fixed-token-1").toString()).doesNotContain("fixed");
        assertThat(AccessToken.of("my-fixed-token-1").matches("my-fixed-token-1")).isTrue();
        assertThat(AccessToken.of("my-fixed-token-1").matches(null)).isFalse();
    }

    // ---- Host and Origin

    @Test
    void aHostThatIsNotLoopbackIsRefusedWhateverTheToken() {
        for (String host : new String[]{"evil.example.org", "127.0.0.1.evil.example.org", "evil.example.org:" + port,
                "localhost.evil.example.org", "169.254.169.254"}) {
            Response response = raw("GET", "/api/v1/servers", Map.of("Host", host, "Cookie",
                    "workbench-token=" + TOKEN));

            assertThat(response.status()).as(host).isEqualTo(403);
            assertThat(response.json().get("type").asText()).isEqualTo("urn:testrunner:problem:forbidden-host");
        }
    }

    @Test
    void theLoopbackNamesAreAccepted() {
        for (String host : new String[]{"127.0.0.1:" + port, "localhost:" + port, "LOCALHOST", "[::1]:" + port}) {
            assertThat(raw("GET", "/api/v1/workbench", Map.of("Host", host, "Cookie", "workbench-token=" + TOKEN))
                    .status()).as(host).isEqualTo(200);
        }
    }

    @Test
    void anOriginOfAnotherSiteIsRefusedAndNoCorsHeaderIsEverSent() {
        for (String origin : new String[]{"http://evil.example.org", "null", "https://127.0.0.1.evil.example.org",
                "http://evil.example.org:" + port, "http://127.0.0.1:3000"}) {
            Response response = raw("POST", "/api/v1/explore/requests", Map.of("Origin", origin, "Cookie",
                    "workbench-token=" + TOKEN, "Content-Type", "application/json"), "{}");

            assertThat(response.status()).as(origin).isEqualTo(403);
            assertThat(response.json().get("type").asText()).isEqualTo("urn:testrunner:problem:forbidden-origin");
            assertThat(response.header("Access-Control-Allow-Origin")).isNull();
        }
    }

    @Test
    void thePageItselfMayCallTheApiWithItsOwnOrigin() {
        Response response = raw("GET", "/api/v1/workbench", Map.of("Origin", "http://127.0.0.1:" + port, "Cookie",
                "workbench-token=" + TOKEN));

        assertThat(response.status()).isEqualTo(200);
        assertThat(response.header("Access-Control-Allow-Origin")).as("no CORS headers, ever").isNull();
    }

    @Test
    void aPreflightFromAnotherSiteIsRefused() {
        Response response = raw("OPTIONS", "/api/v1/servers", Map.of("Origin", "http://evil.example.org",
                "Access-Control-Request-Method", "POST", "Cookie", "workbench-token=" + TOKEN));

        assertThat(response.status()).isEqualTo(403);
        assertThat(response.header("Access-Control-Allow-Origin")).isNull();
    }

    // ---- what a response carries

    @Test
    void everyResponseCarriesNosniffAndAPolicyThatAllowsNothingButItsOwnFilesAndTheApiIsNeverCached() {
        for (Response response : new Response[]{get("/api/v1/workbench"), raw("GET", "/api/v1/servers", Map.of()),
                raw("GET", "/", Map.of("Host", "evil.example.org"))}) {
            assertThat(response.header("X-Content-Type-Options")).isEqualTo("nosniff");
            assertThat(response.header("Content-Security-Policy")).contains("default-src 'none'");
            assertThat(response.header("X-Frame-Options")).isEqualTo("DENY");
            assertThat(response.header("Referrer-Policy")).isEqualTo("no-referrer");
        }
        assertThat(get("/api/v1/workbench").header("Cache-Control")).isEqualTo("no-store");
    }

    @Test
    void theIndexPageGetsAFreshNonceInItsPolicyAndItsMetaAndNoInlineScriptIsAllowed() {
        Response first = get("/");
        Response second = get("/index.html");

        String nonce = first.body().replaceAll("(?s).*csp-nonce\" content=\"([^\"]+)\".*", "$1");
        String other = second.body().replaceAll("(?s).*csp-nonce\" content=\"([^\"]+)\".*", "$1");
        assertThat(first.status()).isEqualTo(200);
        assertThat(nonce).isNotEmpty().isNotEqualTo("__CSP_NONCE__").isNotEqualTo(other);
        assertThat(first.header("Content-Security-Policy")).contains("script-src 'self';")
                .contains("style-src 'self' 'nonce-" + nonce + "'").contains("object-src 'none'")
                .doesNotContain("unsafe-inline").doesNotContain("unsafe-eval");
        assertThat(first.header("Content-Type")).startsWith("text/html");
        assertThat(first.header("Cache-Control")).isEqualTo("no-store");
    }

    @Test
    void theTokenIsNeverInAResponseBodyOrHeader() {
        Response info = get("/api/v1/workbench");

        assertThat(info.body()).doesNotContain(TOKEN);
        assertThat(info.headers().toString()).doesNotContain(TOKEN);
    }
}
