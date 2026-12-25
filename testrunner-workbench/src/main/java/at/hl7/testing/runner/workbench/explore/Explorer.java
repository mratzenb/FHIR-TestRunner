package at.hl7.testing.runner.workbench.explore;

import at.hl7.testing.runner.core.engine.AssertionPreview;
import at.hl7.testing.runner.core.evaluate.EvaluatedValue;
import at.hl7.testing.runner.core.evaluate.Evaluation;
import at.hl7.testing.runner.core.evaluate.EvaluationKind;
import at.hl7.testing.runner.core.evaluate.ExpressionEvaluator;
import at.hl7.testing.runner.core.http.Exchange;
import at.hl7.testing.runner.core.http.HttpHeaders;
import at.hl7.testing.runner.core.model.Assertion;
import at.hl7.testing.runner.core.model.Body;
import at.hl7.testing.runner.core.model.FhirVersion;
import at.hl7.testing.runner.core.model.HttpMethod;
import at.hl7.testing.runner.core.model.TestScript;
import at.hl7.testing.runner.core.report.RunExchanges;
import at.hl7.testing.runner.core.spi.FhirVersionRegistry;
import at.hl7.testing.runner.core.spi.FhirVersionSupport;
import at.hl7.testing.runner.core.spi.TestScriptFormatException;
import at.hl7.testing.runner.core.spi.TestScriptRead;
import at.hl7.testing.runner.workbench.common.WorkbenchException;
import at.hl7.testing.runner.workbench.generator.ExchangeData;
import at.hl7.testing.runner.workbench.server.ServerConnection;
import at.hl7.testing.runner.workbench.server.ServerProfiles;
import at.hl7.testing.runner.workbench.workspace.ServerProfile;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import jakarta.annotation.Nonnull;
import jakarta.annotation.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/**
 * The first job of the workbench: see what a server answers, and what an expression or an assertion makes of it
 * (ADR-0028). It reimplements nothing: a request goes through the runner's own HTTP client and communication log
 * ({@link ServerConnection}), an expression is evaluated by the FHIR version's engine as an assertion does
 * ({@link ExpressionEvaluator}), an assertion is read by the version's reader and decided by the engine's own evaluation
 * ({@link AssertionPreview}).
 *
 * <p>Thread-safe. {@link #close()} stops the evaluation pool.
 */
public final class Explorer implements AutoCloseable {

    private static final ObjectMapper JSON = new ObjectMapper();
    /** The request headers a generator sees: those that say what the content is. */
    private static final List<String> CONTENT_HEADERS = List.of("Accept", "Content-Type", "Prefer", "If-None-Exist",
            "If-Match", "If-None-Match");

    private final ServerConnection connection;
    private final ServerProfiles servers;
    private final FhirVersionRegistry versions;
    private final EvaluationLimits limits;
    private final BoundedEvaluator evaluator;
    private final EvaluationNotes notes = EvaluationNotes.load();

    public Explorer(@Nonnull ServerConnection connection, @Nonnull ServerProfiles servers,
                    @Nonnull FhirVersionRegistry versions, @Nonnull EvaluationLimits limits) {
        this.connection = connection;
        this.servers = servers;
        this.versions = versions;
        this.limits = limits;
        this.evaluator = new BoundedEvaluator(limits);
    }

    /**
     * Sends a request to a configured server. What is sent is what the exchange shows: the headers of the server
     * profile, the access token and the {@code Accept} and {@code Content-Type} that were not given are in it.
     *
     * @throws WorkbenchException {@code not-found} for a server that does not exist, {@code validation} for a request
     *                            that is not acceptable, {@code request-outside-server}, {@code server-unreachable}
     */
    @Nonnull
    public ExchangeView send(@Nonnull ExploreRequest request) {
        ServerProfile server = servers.get(request.serverId());
        HttpMethod method;
        try {
            method = HttpMethod.parse(request.method());
        } catch (IllegalArgumentException e) {
            throw WorkbenchException.invalid(e.getMessage());
        }
        Map<String, String> headers = new LinkedHashMap<>();
        if (request.headers() != null) {
            headers.putAll(request.headers());
        }
        if (request.accept() != null && !request.accept().isBlank() && !has(headers, "Accept")) {
            headers.put("Accept", request.accept().trim());
        }
        if (!has(headers, "Accept") && server.headers().keySet().stream().noneMatch("Accept"::equalsIgnoreCase)) {
            headers.put("Accept", "application/fhir+json");
        }
        Body body = null;
        if (request.body() != null && !request.body().isEmpty()) {
            if (!method.sendsBody()) {
                throw WorkbenchException.invalid("A " + method + " request has no body: leave it out, or use POST, PUT"
                        + " or PATCH");
            }
            if (!has(headers, "Content-Type") && server.headers().keySet().stream()
                    .noneMatch("Content-Type"::equalsIgnoreCase)) {
                headers.put("Content-Type", request.body().stripLeading().startsWith("<") ? "application/fhir+xml"
                        : "application/fhir+json");
            }
            String contentType = headers.entrySet().stream().filter(h -> h.getKey().equalsIgnoreCase("Content-Type"))
                    .map(Map.Entry::getValue).findFirst().orElse(null);
            body = Body.of(request.body(), contentType);
        }
        return view(connection.send(server, method, request.path(), headers, body));
    }

    /**
     * An exchange of this session.
     *
     * @throws WorkbenchException {@code not-found} if it is not one of the last of this session; the communication log on
     *                            disk still has its bytes ({@link #raw})
     */
    @Nonnull
    public ExchangeView exchange(@Nonnull String id) {
        return view(sent(id));
    }

    /**
     * An exchange of this session as data for a generator (ADR-0037, ADR-0031): the path relative to the server's base – no URL,
     * no server –, the headers that say what the content is, the response headers with every secret masked, and the bodies as
     * text. A generator is never given a credential.
     *
     * @throws WorkbenchException {@code not-found} if it is not one of the last of this session, or its server no longer exists
     */
    @Nonnull
    public ExchangeData exchangeData(@Nonnull String id) {
        ServerConnection.Sent sent = sent(id);
        Exchange exchange = sent.exchange();
        ServerProfile server = servers.list().stream().filter(s -> s.id().equals(sent.serverId())).findFirst()
                .orElseThrow(() -> WorkbenchException.notFound("server of the exchange, server", sent.serverId()));
        String base = server.baseUrl().replaceAll("/+$", "");
        String uri = exchange.request().uri().toString();
        String path = uri.startsWith(base) ? uri.substring(base.length()).replaceFirst("^/+", "") : uri;
        Map<String, List<String>> requestHeaders = new LinkedHashMap<>();
        for (String name : CONTENT_HEADERS) {
            exchange.request().headers().first(name).ifPresent(value -> requestHeaders.put(name, List.of(value)));
        }
        Map<String, List<String>> responseHeaders = new LinkedHashMap<>();
        connection.redact(exchange.response().headers()).asMap().forEach((name, values) ->
                responseHeaders.put(name, List.copyOf(values)));
        Body requestBody = exchange.request().body();
        Body responseBody = exchange.response().body();
        return new ExchangeData(exchange.requestId(), exchange.request().method().name(), path, requestHeaders,
                requestBody == null || requestBody.length() == 0 || !requestBody.isText() ? null : requestBody.text(),
                exchange.response().status(), responseHeaders,
                responseBody.length() == 0 || !responseBody.isText() ? null : responseBody.text());
    }

    /** The bytes of an exchange as the communication log of this session wrote them. */
    @Nonnull
    public RawExchange raw(@Nonnull String id) {
        RunExchanges.Exchange exchange = connection.exchanges().find(id)
                .orElseThrow(() -> WorkbenchException.notFound("exchange", id));
        return new RawExchange(id, exchange.request(), exchange.response(), exchange.error());
    }

    /**
     * Evaluates an expression or a path on the body of an exchange or on a given body, as an assertion or a variable of a
     * TestScript does, with the engine of the FHIR version. An expression that cannot be evaluated is the result, with the
     * reason, not an error of the request – it is what the person is looking for.
     *
     * @throws WorkbenchException {@code validation} for a request that is not acceptable, {@code not-found} for an
     *                            exchange that is not in this session, {@code evaluation-timeout}, {@code evaluation-busy}
     */
    @Nonnull
    public EvaluationView evaluate(@Nonnull EvaluationRequest request) {
        EvaluationKind kind = kind(request.kind());
        if (request.expression() == null || request.expression().isBlank()) {
            throw WorkbenchException.invalid("The expression is required");
        }
        Optional<ServerConnection.Sent> sent = request.exchangeId() == null || request.exchangeId().isBlank()
                ? Optional.empty() : Optional.of(sent(request.exchangeId()));
        Body body = sent.isPresent() ? exchangeBody(sent.get().exchange(), request.target()) : givenBody(request);
        FhirVersion version = version(request.version(), sent);
        FhirVersionSupport support = support(version);
        ExpressionEvaluator expressions = new ExpressionEvaluator(support.fhirPath());
        Evaluation evaluation = evaluator.run(() -> expressions.evaluate(kind, body, request.expression()));
        List<ValueView> values = new ArrayList<>();
        int characters = 0;
        boolean truncated = false;
        for (EvaluatedValue value : evaluation.values()) {
            if (values.size() >= limits.maxValues() || characters + value.text().length() > limits.maxCharacters()) {
                truncated = true;
                break;
            }
            characters += value.text().length();
            values.add(new ValueView(value.type(), value.text()));
        }
        return new EvaluationView(kind.name().toLowerCase(Locale.ROOT), request.expression(), version.name(), values,
                evaluation.values().size(), truncated, evaluation.error(),
                notes.forEvaluation(kind, version, request.expression(), evaluation.values().size()));
    }

    /**
     * What the runner would decide about an assertion on an exchange of this session: {@code pass}, {@code fail} with the
     * engine's message, or {@code error}. The assertion is JSON as it is written in a TestScript of the version; it is read
     * by that version's reader, so what is accepted here is what the runner accepts. What a preview cannot know it says:
     * an assertion with a variable is an {@code error}, and {@code validateProfileId} is not validated.
     *
     * @throws WorkbenchException {@code validation} for an assertion that is no JSON object or that the version's reader
     *                            rejects, {@code not-found} for an exchange that is not in this session
     */
    @Nonnull
    public PreviewView preview(@Nonnull PreviewRequest request) {
        ServerConnection.Sent sent = sent(request.exchangeId());
        FhirVersion version = version(request.version(), Optional.of(sent));
        FhirVersionSupport support = support(version);
        TestScriptRead read = readAssertion(support, request.assertion());
        List<String> notes = new ArrayList<>(read.warnings());
        Assertion assertion = read.testScript().tests().stream().flatMap(t -> t.actions().stream())
                .filter(Assertion.class::isInstance).map(Assertion.class::cast).findFirst()
                .orElseThrow(() -> WorkbenchException.invalid("The JSON holds no assertion (TestScript.test.action.assert)"));
        AssertionPreview preview = AssertionPreview.of(version, support.fhirPath());
        AssertionPreview.Verdict verdict = evaluator.run(() -> preview.preview(assertion,
                AssertionPreview.Subject.of(sent.exchange())));
        return new PreviewView(verdict.outcome().name().toLowerCase(Locale.ROOT), verdict.description(),
                verdict.message(), verdict.warning(), verdict.requestId(), version.name(), notes);
    }

    /** The FHIR version an exchange is handled in: the one asked for, else that of its server, else the newest. */
    @Nonnull
    public FhirVersion versionOf(@Nonnull String exchangeId, @Nullable String asked) {
        return version(asked, Optional.of(sent(exchangeId)));
    }

    /** The FHIR version module for a version. */
    @Nonnull
    public FhirVersionSupport supportFor(@Nonnull FhirVersion version) {
        return support(version);
    }

    /**
     * Runs a task that evaluates expressions on the explorer's bounded pool, with its time limit (ADR-0030): what a tool on top
     * of the explorer does with the engine is bounded like what the explorer does.
     *
     * @throws WorkbenchException {@code evaluation-timeout}, {@code evaluation-busy}
     */
    @Nonnull
    public <T> T bounded(@Nonnull Supplier<T> task) {
        return evaluator.run(task);
    }

    @Override
    public void close() {
        evaluator.close();
    }

    private TestScriptRead readAssertion(FhirVersionSupport support, String assertion) {
        JsonNode node;
        try {
            node = JSON.readTree(assertion);
        } catch (JsonProcessingException e) {
            throw WorkbenchException.invalid("The assertion is no valid JSON: " + e.getOriginalMessage());
        }
        if (node == null || !node.isObject()) {
            throw WorkbenchException.invalid("The assertion must be a JSON object, as TestScript.test.action.assert is");
        }
        ObjectNode script = JSON.createObjectNode();
        script.put("resourceType", "TestScript");
        script.put("url", "urn:workbench:assertion-preview");
        script.put("name", "AssertionPreview");
        script.put("status", "draft");
        script.putArray("test").addObject().putArray("action").addObject().set("assert", node);
        try {
            return support.readTestScript(Body.json(script.toString()));
        } catch (TestScriptFormatException e) {
            throw WorkbenchException.invalid("The assertion is not valid in FHIR " + support.version() + ": "
                    + e.getMessage());
        }
    }

    private ServerConnection.Sent sent(String id) {
        return connection.find(id).orElseThrow(() -> WorkbenchException.notFound("exchange in this session", id));
    }

    private Body exchangeBody(Exchange exchange, String target) {
        if (target == null || target.isBlank() || target.equalsIgnoreCase("response")) {
            return exchange.response().body();
        }
        if (target.equalsIgnoreCase("request")) {
            return exchange.request().body() == null ? Body.json("") : exchange.request().body();
        }
        throw WorkbenchException.invalid("The target is 'response' or 'request', not '" + target + "'");
    }

    private static Body givenBody(EvaluationRequest request) {
        if (request.body() == null) {
            throw WorkbenchException.invalid("Give an exchange or a body to evaluate on");
        }
        return Body.of(request.body(), request.contentType());
    }

    private static EvaluationKind kind(String kind) {
        if (kind == null) {
            throw WorkbenchException.invalid("The kind is required: fhirpath, jsonpath or xpath");
        }
        try {
            return EvaluationKind.valueOf(kind.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw WorkbenchException.invalid("The kind is fhirpath, jsonpath or xpath, not '" + kind + "'");
        }
    }

    /** The version asked for, else that of the exchange's server, else the newest the workbench has a module for. */
    private FhirVersion version(String asked, Optional<ServerConnection.Sent> sent) {
        if (asked != null && !asked.isBlank()) {
            try {
                return FhirVersion.parse(asked);
            } catch (IllegalArgumentException e) {
                throw WorkbenchException.invalid(e.getMessage());
            }
        }
        if (sent.isPresent()) {
            Optional<FhirVersion> fromServer = servers.list().stream()
                    .filter(s -> s.id().equals(sent.get().serverId())).map(ServerProfile::fhirVersion)
                    .filter(v -> v != null).map(FhirVersion::parse).findFirst();
            if (fromServer.isPresent() && versions.versions().contains(fromServer.get())) {
                return fromServer.get();
            }
        }
        return versions.versions().stream().max(Comparator.naturalOrder())
                .orElseThrow(() -> WorkbenchException.invalid("No FHIR version module is available"));
    }

    private FhirVersionSupport support(FhirVersion version) {
        return versions.get(version).orElseThrow(() -> WorkbenchException.invalid("There is no module for FHIR "
                + version + " here; available: " + versions.versions().stream().map(Enum::name)
                .collect(Collectors.joining(", "))));
    }

    private ExchangeView view(ServerConnection.Sent sent) {
        Exchange exchange = sent.exchange();
        RequestView request = new RequestView(headers(exchange.request().headers()),
                BodyView.of(exchange.request().body(), limits.maxBodyShown()));
        ResponseView response = new ResponseView(exchange.response().status(), exchange.response().reason(),
                exchange.response().httpVersion(), headers(exchange.response().headers()),
                BodyView.of(exchange.response().body(), limits.maxBodyShown()));
        return new ExchangeView(exchange.requestId(), sent.serverId(), exchange.request().method().name(),
                exchange.request().uri().toString(), sent.at().toString(), exchange.duration().toMillis(), request,
                response);
    }

    private List<HeaderView> headers(HttpHeaders headers) {
        List<HeaderView> views = new ArrayList<>();
        connection.redact(headers).asMap().forEach((name, values) -> values.forEach(value ->
                views.add(new HeaderView(name, value))));
        views.sort(Comparator.comparing(h -> h.name().toLowerCase(Locale.ROOT)));
        return views;
    }

    private static boolean has(Map<String, String> headers, String name) {
        return headers.keySet().stream().anyMatch(name::equalsIgnoreCase);
    }
}
