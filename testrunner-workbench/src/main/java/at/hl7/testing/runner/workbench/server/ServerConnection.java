package at.hl7.testing.runner.workbench.server;

import at.hl7.testing.runner.core.config.OAuth2Config;
import at.hl7.testing.runner.core.http.AccessTokens;
import at.hl7.testing.runner.core.http.CommunicationLog;
import at.hl7.testing.runner.core.http.Exchange;
import at.hl7.testing.runner.core.http.FhirHttpClient;
import at.hl7.testing.runner.core.http.FhirRequest;
import at.hl7.testing.runner.core.http.HttpHeaders;
import at.hl7.testing.runner.core.http.HttpTransport;
import at.hl7.testing.runner.core.model.Body;
import at.hl7.testing.runner.core.model.HttpMethod;
import at.hl7.testing.runner.core.report.RunExchanges;
import at.hl7.testing.runner.workbench.common.References;
import at.hl7.testing.runner.workbench.common.WorkbenchException;
import at.hl7.testing.runner.workbench.workspace.OAuth2Profile;
import at.hl7.testing.runner.workbench.workspace.ServerProfile;
import jakarta.annotation.Nonnull;
import jakarta.annotation.Nullable;

import java.net.URI;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import java.util.regex.Pattern;

/**
 * Sends requests to the servers of the workspace – and only to them (ADR-0031): a request is a server profile and a path
 * relative to its base, never a URL, and a redirect is shown, not followed. It is the runner's own client
 * ({@link FhirHttpClient}): the request gets a request id, the configured headers and the OAuth2 token, and the exchange
 * is written to a communication log on disk like a run's, so that nothing is sent that is not on disk afterwards. Headers
 * that carry credentials are masked there and in everything the API returns.
 *
 * <p>The request ids are unique within a session, the folder of one start of the workbench:
 * {@code <workspace>/.workbench/explore/session_<time>/communication/}. The last exchanges are kept in memory, bounded.
 * Thread-safe.
 */
public final class ServerConnection {

    /** How many exchanges are kept in memory; older ones are still on disk. */
    static final int KEPT = 200;

    private static final Pattern SCHEME = Pattern.compile("^[A-Za-z][A-Za-z0-9+.-]*:.*");
    private static final Pattern HEADER_NAME = Pattern.compile("[!#$%&'*+.^_`|~0-9A-Za-z-]+");
    /** Headers the HTTP client sets itself. */
    private static final Set<String> SET_BY_CLIENT = Set.of("host", "content-length", "connection", "expect", "upgrade",
            "transfer-encoding");

    private final HttpTransport transport;
    private final Path session;
    private final List<String> redactHeaders;
    private final Function<String, String> environment;
    private final Clock clock;
    private final AtomicInteger requests = new AtomicInteger();
    private final Map<String, Sent> kept = new LinkedHashMap<>();
    private final Map<String, Tokens> tokens = new ConcurrentHashMap<>();

    /**
     * @param transport     sends the requests; it must not follow redirects
     * @param session       the folder of this session, below which the communication log is written
     * @param redactHeaders the headers whose values are masked in the log and in what the API returns
     * @param environment   gives the value of an environment variable, {@code null} if it is not set
     */
    public ServerConnection(@Nonnull HttpTransport transport, @Nonnull Path session,
                            @Nonnull List<String> redactHeaders, @Nonnull Function<String, String> environment,
                            @Nonnull Clock clock) {
        this.transport = transport;
        this.session = session;
        this.redactHeaders = List.copyOf(redactHeaders);
        this.environment = environment;
        this.clock = clock;
    }

    /**
     * An exchange with a server.
     *
     * @param exchange the request as sent and the response as received, headers unmasked: mask them with
     *                 {@link #redact} before they leave the process
     * @param serverId the server profile it was sent to
     * @param at       when it was sent
     */
    public record Sent(@Nonnull Exchange exchange, @Nonnull String serverId, @Nonnull Instant at) {
    }

    /**
     * Sends a request to a server.
     *
     * @param path    relative to the base of the server, e.g. {@code Patient?name=Muster}; an absolute URL is accepted
     *                only if it is below the base of that server (a link of a paged bundle)
     * @param headers the request's headers; they replace the server's headers of the same name
     * @param body    the body; none for a request without one
     * @throws WorkbenchException {@code validation} for a header or path that is not acceptable or an environment
     *                            variable that is not set, {@code request-outside-server} for a URL elsewhere,
     *                            {@code server-unreachable} if no response came
     */
    @Nonnull
    public Sent send(@Nonnull ServerProfile server, @Nonnull HttpMethod method, @Nonnull String path,
                     @Nonnull Map<String, String> headers, @Nullable Body body) {
        URI target = target(server.baseUrl(), path);
        List<String> problems = new ArrayList<>();
        HttpHeaders sent = requestHeaders(headers, problems);
        Set<String> missing = new LinkedHashSet<>();
        HttpHeaders defaults = defaultHeaders(server, missing);
        AccessTokens access = access(server, missing);
        if (!missing.isEmpty()) {
            problems.add("The environment variable" + (missing.size() > 1 ? "s " : " ") + String.join(", ", missing)
                    + (missing.size() > 1 ? " are" : " is") + " not set; the server '" + server.id()
                    + "' refers to " + (missing.size() > 1 ? "them" : "it"));
        }
        if (!problems.isEmpty()) {
            throw WorkbenchException.invalid(problems);
        }
        CommunicationLog log = CommunicationLog.toFolder(session.resolve(RunExchanges.COMMUNICATION), "explore",
                        server.baseUrl().replaceAll("/+$", "")).redacting(redactHeaders);
        FhirHttpClient client = new FhirHttpClient(transport, requests, log, defaults, access);
        try {
            Exchange exchange = client.send(new FhirRequest(method, target, sent, body));
            Sent record = new Sent(exchange, server.id(), clock.instant());
            synchronized (kept) {
                kept.put(exchange.requestId(), record);
                if (kept.size() > KEPT) {
                    kept.remove(kept.keySet().iterator().next());
                }
            }
            return record;
        } catch (FhirHttpClient.ExchangeFailedException e) {
            throw WorkbenchException.unreachable(e.getMessage(), e.requestId(), e);
        }
    }

    /** An exchange of this session, still in memory. */
    @Nonnull
    public Optional<Sent> find(@Nonnull String requestId) {
        synchronized (kept) {
            return Optional.ofNullable(kept.get(requestId));
        }
    }

    /** The communication log of this session: the bytes exchanged, by request id. */
    @Nonnull
    public RunExchanges exchanges() {
        return RunExchanges.of(session);
    }

    /** Headers as the API shows them: the values of the headers that carry credentials masked. */
    @Nonnull
    public HttpHeaders redact(@Nonnull HttpHeaders headers) {
        return headers.redacted(redactHeaders);
    }

    /** The names of the headers whose values are secret. */
    @Nonnull
    public List<String> redactHeaders() {
        return redactHeaders;
    }

    /**
     * Where a request to {@code path} goes: the base of the server and the path below it.
     *
     * @throws WorkbenchException {@code request-outside-server} for a URL or path that leaves the server,
     *                            {@code validation} for a path that is no URI
     */
    @Nonnull
    static URI target(@Nonnull String baseUrl, @Nonnull String path) {
        String base = baseUrl.trim().replaceAll("/+$", "");
        String relative = path.trim();
        if (SCHEME.matcher(relative).matches()) {
            if (relative.regionMatches(true, 0, base, 0, base.length()) && (relative.length() == base.length()
                    || "/?".indexOf(relative.charAt(base.length())) >= 0)) {
                relative = relative.substring(base.length());
            } else {
                throw WorkbenchException.of(WorkbenchException.Kind.REQUEST_OUTSIDE_SERVER, "'" + path
                        + "' is not below the base of the server (" + base + "): a request goes to a configured server,"
                        + " by a path relative to its base");
            }
        } else if (relative.startsWith("//")) {
            throw WorkbenchException.of(WorkbenchException.Kind.REQUEST_OUTSIDE_SERVER, "'" + path
                    + "' names another host: a request goes to a configured server, by a path relative to its base");
        }
        if (relative.startsWith("/")) {
            relative = relative.substring(1);
        }
        if (relative.chars().anyMatch(c -> c <= ' ' || c == '\\' || c == 0x7f)) {
            throw WorkbenchException.invalid("The path '" + path + "' has a space, a control character or a backslash;"
                    + " write them percent-encoded (%20)");
        }
        String route = relative.contains("?") ? relative.substring(0, relative.indexOf('?')) : relative;
        if (Pattern.compile("(^|/)(\\.|%2e){2}(/|$)", Pattern.CASE_INSENSITIVE).matcher(route).find()) {
            throw WorkbenchException.of(WorkbenchException.Kind.REQUEST_OUTSIDE_SERVER, "The path '" + path
                    + "' leaves the base of the server with '..'");
        }
        URI baseUri = URI.create(base);
        URI target;
        try {
            target = URI.create(base + (relative.isEmpty() || relative.startsWith("?") ? "" : "/") + relative);
        } catch (IllegalArgumentException e) {
            throw WorkbenchException.invalid("The path '" + path + "' is no URI: " + e.getMessage());
        }
        if (!sameServer(baseUri, target)) {
            throw WorkbenchException.of(WorkbenchException.Kind.REQUEST_OUTSIDE_SERVER, "'" + path
                    + "' would not go to the server (" + base + ")");
        }
        return target;
    }

    private static boolean sameServer(URI base, URI target) {
        String basePath = base.getRawPath() == null ? "" : base.getRawPath();
        return base.getScheme().equalsIgnoreCase(target.getScheme())
                && base.getHost().equalsIgnoreCase(target.getHost()) && base.getPort() == target.getPort()
                && target.getRawUserInfo() == null
                && (target.getRawPath() == null ? "" : target.getRawPath()).startsWith(basePath);
    }

    private static HttpHeaders requestHeaders(Map<String, String> headers, List<String> problems) {
        Map<String, List<String>> fields = new LinkedHashMap<>();
        headers.forEach((name, value) -> {
            if (!HEADER_NAME.matcher(name).matches()) {
                problems.add("'" + name + "' is no header name");
            } else if (SET_BY_CLIENT.contains(name.toLowerCase(Locale.ROOT))) {
                problems.add("The header " + name + " is set by the HTTP client");
            } else if (value == null || value.chars().anyMatch(c -> c < ' ' && c != '\t' || c == 0x7f)) {
                problems.add("The value of the header " + name + " has a control character");
            } else {
                fields.put(name, List.of(value));
            }
        });
        return HttpHeaders.of(fields);
    }

    /** The headers of the profile, references resolved; what is not set is added to {@code missing}. */
    private HttpHeaders defaultHeaders(ServerProfile server, Set<String> missing) {
        Map<String, List<String>> fields = new LinkedHashMap<>();
        server.headers().forEach((name, value) -> fields.put(name,
                List.of(References.resolve(value, environment, missing))));
        return HttpHeaders.of(fields);
    }

    private AccessTokens access(ServerProfile server, Set<String> missing) {
        OAuth2Profile profile = server.oauth2();
        if (profile == null) {
            tokens.remove(server.id());
            return null;
        }
        OAuth2Config config = new OAuth2Config(URI.create(profile.tokenUrl()),
                References.resolve(profile.clientId(), environment, missing),
                References.resolve(profile.clientSecret(), environment, missing), profile.scope(),
                OAuth2Config.ClientAuthentication.valueOf(profile.clientAuthentication()));
        // a token is kept while the profile stays as it is, and fetched again when it changed
        return tokens.compute(server.id(), (id, known) -> known != null && known.config.equals(config) ? known
                : new Tokens(config, new AccessTokens(config, transport, clock))).tokens;
    }

    private record Tokens(OAuth2Config config, AccessTokens tokens) {
    }
}
