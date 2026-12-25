package at.hl7.testing.runner.workbench.web.security;

import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Which {@code Origin} may call which {@code Host} (ADR-0031); the other rules are in {@code SecurityTest}, over real HTTP. */
class SecurityFilterTest {

    private final AccessToken token = AccessToken.of("my-fixed-token-1");

    @Test
    void theOriginIsTheHostOfTheRequestWithItsPort() throws Exception {
        assertThat(status("127.0.0.1:8100", "http://127.0.0.1:8100")).isEqualTo(200);
        assertThat(status("LOCALHOST:8100", "http://localhost:8100")).isEqualTo(200);
        assertThat(status("[::1]:8100", "http://[::1]:8100")).isEqualTo(200);
        assertThat(status("localhost", "http://localhost")).as("the default port is left out").isEqualTo(200);
        assertThat(status("localhost:80", "http://localhost")).isEqualTo(200);
    }

    /** Another program of this machine is another site: its pages are on a port of their own. */
    @Test
    void anotherPortOrNameOfThisMachineIsAnotherOrigin() throws Exception {
        for (String origin : List.of("http://127.0.0.1:3000", "http://127.0.0.1", "http://localhost:8100", "http://[::1]:8100",
                "https://127.0.0.1", "ftp://127.0.0.1:8100", "http://me@127.0.0.1:8100", "http://127.0.0.1:x", "null", "")) {
            assertThat(status("127.0.0.1:8100", origin)).as(origin).isEqualTo(403);
        }
    }

    @Test
    void aProxyThatTerminatesTlsKeepsWorking() throws Exception {
        assertThat(status("bench.example", "https://bench.example", "bench.example")).as("it passes the Host on").isEqualTo(200);
        assertThat(status("127.0.0.1:8100", "https://bench.example", "bench.example")).as("it sets a Host of its own")
                .isEqualTo(200);
        assertThat(status("127.0.0.1:8100", "https://other.example", "bench.example")).isEqualTo(403);
    }

    private int status(String host, String origin, String... allowedHosts) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/v1/runs");
        request.addHeader("Host", host);
        request.addHeader("Origin", origin);
        request.setCookies(new Cookie(SecurityFilter.COOKIE, token.value()));
        MockHttpServletResponse response = new MockHttpServletResponse();
        new SecurityFilter(token, List.of(allowedHosts)).doFilter(request, response, new MockFilterChain());
        return response.getStatus();
    }
}
