package at.hl7.testing.runner.workbench.web.security;

import jakarta.annotation.Nonnull;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.UriComponentsBuilder;

import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * The rules of ADR-0031 for a web server on the machine of one person, applied to every request before anything else:
 *
 * <ol>
 *   <li>{@code Host} must be a loopback name or a configured one – that defeats DNS rebinding;</li>
 *   <li>{@code Origin}, if there is one, must be such a host too – that defeats requests from other sites; no CORS headers
 *       are ever sent;</li>
 *   <li>the access token must be presented, as the {@code HttpOnly; SameSite=Strict} cookie that the link printed at start
 *       sets (<code>/?token=…</code>, answered with a redirect that drops the token from the address), compared in
 *       constant time;</li>
 *   <li>every response carries {@code nosniff} and a CSP that allows nothing but the page's own files; the API's answers
 *       are never cached. The one exception is the HTML report of a run, which may be framed by this application.</li>
 * </ol>
 */
public final class SecurityFilter extends OncePerRequestFilter {

    /** The name of the cookie that holds the token. */
    public static final String COOKIE = "workbench-token";
    /** The query parameter of the link printed at start. */
    public static final String PARAMETER = "token";

    private static final Set<String> LOOPBACK = Set.of("127.0.0.1", "localhost", "[::1]");
    private static final Pattern REPORT = Pattern.compile("/api/v1/runs/[^/]+/report");

    private final AccessToken token;
    private final Set<String> hosts;

    /**
     * @param token        the access token of this start
     * @param allowedHosts host names that are accepted besides the loopback names
     */
    public SecurityFilter(@Nonnull AccessToken token, @Nonnull List<String> allowedHosts) {
        this.token = token;
        this.hosts = Stream.concat(LOOPBACK.stream(), allowedHosts.stream().map(h -> h.toLowerCase(Locale.ROOT)))
                .collect(Collectors.toUnmodifiableSet());
    }

    @Override
    protected void doFilterInternal(@Nonnull HttpServletRequest request, @Nonnull HttpServletResponse response,
                                    @Nonnull FilterChain chain) throws ServletException, IOException {
        headers(request, response);
        if (!hostAllowed(request.getHeader(HttpHeaders.HOST))) {
            refuse(response, 403, "forbidden-host", "The request is addressed to a host this workbench does not answer"
                    + " for. It is a local tool: use http://127.0.0.1:<port>/");
            return;
        }
        String origin = request.getHeader(HttpHeaders.ORIGIN);
        if (origin != null && !originAllowed(origin)) {
            refuse(response, 403, "forbidden-origin", "Requests from other origins are not accepted");
            return;
        }
        String presented = presentedToken(request);
        if (token.matches(request.getParameter(PARAMETER)) && "GET".equals(request.getMethod())) {
            setCookie(request, response);
            response.setStatus(302);
            response.setHeader(HttpHeaders.LOCATION, withoutToken(request));
            return;
        }
        if (!token.matches(presented)) {
            refuse(response, 401, "unauthorized", "Open the link the workbench printed at start (it carries the access"
                    + " token); a new start has a new token unless workbench.token is set");
            return;
        }
        chain.doFilter(request, response);
    }

    private void headers(HttpServletRequest request, HttpServletResponse response) {
        response.setHeader("X-Content-Type-Options", "nosniff");
        response.setHeader("Referrer-Policy", "no-referrer");
        response.setHeader("X-Frame-Options", "DENY");
        // the page's own files only; the page that needs a nonce sets its own policy (IndexController)
        response.setHeader("Content-Security-Policy", "default-src 'none'; frame-ancestors 'none'; base-uri 'none'");
        if (request.getRequestURI().startsWith("/api/")) {
            response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        }
        if ("GET".equals(request.getMethod()) && REPORT.matcher(request.getRequestURI()).matches()) {
            // the HTML report of a run (ADR-0031): no script, only its own inline styles, and it may be shown in a frame of
            // this application – the one page that may be framed, and by this origin alone
            response.setHeader("Content-Security-Policy", "default-src 'none'; style-src 'unsafe-inline'; frame-ancestors 'self';"
                    + " base-uri 'none'");
            response.setHeader("X-Frame-Options", "SAMEORIGIN");
        }
    }

    boolean hostAllowed(String hostHeader) {
        if (hostHeader == null || hostHeader.isBlank()) {
            return false;
        }
        String host = hostHeader.toLowerCase(Locale.ROOT).trim();
        if (host.startsWith("[")) {
            int end = host.indexOf(']');
            host = end < 0 ? host : host.substring(0, end + 1);
        } else if (host.indexOf(':') >= 0) {
            host = host.substring(0, host.indexOf(':'));
        }
        return hosts.contains(host);
    }

    private boolean originAllowed(String origin) {
        try {
            URI uri = new URI(origin);
            String scheme = uri.getScheme();
            return uri.getHost() != null && ("http".equals(scheme) || "https".equals(scheme))
                    && hostAllowed(uri.getRawAuthority());
        } catch (URISyntaxException e) {
            return false;
        }
    }

    private String presentedToken(HttpServletRequest request) {
        Cookie[] cookies = request.getCookies();
        if (cookies != null) {
            for (Cookie cookie : cookies) {
                if (COOKIE.equals(cookie.getName())) {
                    return cookie.getValue();
                }
            }
        }
        return null;
    }

    private void setCookie(HttpServletRequest request, HttpServletResponse response) {
        // set by hand: Servlet's Cookie has no SameSite before its own attribute map
        response.addHeader(HttpHeaders.SET_COOKIE, COOKIE + "=" + token.value() + "; Path=/; HttpOnly; SameSite=Strict"
                + (request.isSecure() ? "; Secure" : ""));
    }

    /** The address of the request without the token, the rest of the query kept. */
    private static String withoutToken(HttpServletRequest request) {
        UriComponentsBuilder target = UriComponentsBuilder.newInstance().path(request.getRequestURI());
        request.getParameterMap().forEach((name, values) -> {
            if (!PARAMETER.equals(name)) {
                for (String value : values) {
                    target.queryParam(name, value);
                }
            }
        });
        return target.build().encode(StandardCharsets.UTF_8).toUriString();
    }

    private void refuse(HttpServletResponse response, int status, String type, String detail) throws IOException {
        response.setStatus(status);
        response.setContentType("application/problem+json");
        response.setCharacterEncoding("UTF-8");
        response.getWriter().write("{\"type\":\"urn:testrunner:problem:" + type + "\",\"title\":\"" + type
                + "\",\"status\":" + status + ",\"detail\":\"" + detail.replace("\\", "\\\\").replace("\"", "\\\"")
                + "\"}");
    }
}
