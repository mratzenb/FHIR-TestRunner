package at.hl7.testing.runner.core.engine;

import at.hl7.testing.runner.core.content.MediaTypes;
import at.hl7.testing.runner.core.content.ResourceContent;
import at.hl7.testing.runner.core.content.UrlEncoding;
import at.hl7.testing.runner.core.http.FhirRequest;
import at.hl7.testing.runner.core.http.HttpHeaders;
import at.hl7.testing.runner.core.http.JdkHttpTransport;
import at.hl7.testing.runner.core.model.Body;
import at.hl7.testing.runner.core.model.ContentFormat;
import at.hl7.testing.runner.core.model.HttpMethod;
import at.hl7.testing.runner.core.model.Operation;
import at.hl7.testing.runner.core.model.OperationType;
import at.hl7.testing.runner.core.model.RequestHeader;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * Builds the HTTP request of an operation whose variables have been resolved. What an operation needs to be built at
 * all is decided by {@link ActionRules}.
 *
 * <p>URL, in order of precedence:
 * <ol>
 *   <li>{@code url} as it is</li>
 *   <li>{@code [base]/[resource][params]}</li>
 *   <li>derived from the type: {@code [base]} for transaction and batch, {@code [base]/metadata} for capabilities,
 *       {@code [base]/[type]/[id](/_history(/[vid]))} from {@code targetId}, {@code [base]/[type]} otherwise</li>
 * </ol>
 */
final class RequestFactory {

    private final ExecutionState state;

    RequestFactory(ExecutionState state) {
        this.state = state;
    }

    /**
     * The request of an operation to the server with base URL {@code base}. A {@code targetId} or {@code sourceId}
     * naming a fixture uses it as it is on the server the state answers for ({@link ExecutionState#onServer}).
     */
    FhirRequest create(Operation operation, String base) {
        List<String> problems = ActionRules.problems(operation);
        if (!problems.isEmpty()) {
            // reported before the run by TestScriptChecks already; repeated for callers that skip those checks
            throw new TestScriptException(String.join("; ", problems));
        }
        HttpMethod method = ActionRules.method(operation);
        Body body = body(operation);
        String url = url(operation, body, base);
        if (operation.encodeRequestUrl()) {
            url = UrlEncoding.encode(url);
        }
        if (operation.type() == OperationType.UPDATE && body != null && body.format() != ContentFormat.OTHER) {
            // an update carries the id of the URL ([base]/[type]/[id]), otherwise the server rejects it; a conditional
            // update ([base]/[type]?[search]) names no id, its body is sent as it is
            Body sent = body;
            String id = instanceId(url, read(() -> ResourceContent.resourceType(sent), content(operation)));
            if (id != null) {
                body = read(() -> ResourceContent.withId(sent, id), content(operation));
            }
        }
        return new FhirRequest(method, uri(url), headers(operation, body), body);
    }

    private Body body(Operation operation) {
        return operation.sourceId() == null ? null : state.require(operation.sourceId(), "sourceId").body();
    }

    /** The URL; {@link ActionRules#problems(Operation)} ensures there is enough to build one, unless from the body. */
    private String url(Operation operation, Body body, String base) {
        if (operation.url() != null) {
            return operation.url();
        }
        if (operation.params() != null) {
            String params = operation.params();
            if (!params.startsWith("/") && !params.startsWith("?")) {
                params = "/" + params;
            }
            return base + (operation.resource() != null ? "/" + operation.resource() : "") + params;
        }
        OperationType type = operation.type();
        if (type == OperationType.TRANSACTION || type == OperationType.BATCH) {
            return base;
        }
        if (type == OperationType.CAPABILITIES) {
            return base + "/metadata";
        }
        if (operation.targetId() != null) {
            return targetUrl(operation, base);
        }
        String resource = operation.resource();
        if (resource == null && body != null && body.format() != ContentFormat.OTHER) {
            resource = read(() -> ResourceContent.resourceType(body), content(operation));
        }
        if (resource == null) {
            throw new TestScriptException("The URL cannot be determined for operation '"
                    + ActionRules.typeName(operation) + "': it has no resource, params, url or targetId, and sourceId '"
                    + operation.sourceId() + "' is no FHIR resource");
        }
        if (type == OperationType.HISTORY) {
            return base + "/" + resource + "/_history";
        }
        return base + "/" + resource;
    }

    private String targetUrl(Operation operation, String base) {
        Source target = state.require(operation.targetId(), "targetId");
        String type;
        String id;
        String version = null;
        switch (target) {
            case Source.Fixture fixture -> {
                if (fixture.serverId() == null) {
                    throw new TestScriptException("targetId '" + fixture.id()
                            + "' is a fixture that has not been created on the server");
                }
                type = fixture.resourceType();
                id = fixture.serverId();
            }
            case Source.Response response -> {
                Map<String, String> location = response.headers().first("Location")
                        .or(() -> response.headers().first("Content-Location"))
                        .map(ResourceContent::parseLocation).orElse(Map.of());
                Body body = response.body();
                boolean hasResource = !body.isEmpty() && body.format() != ContentFormat.OTHER;
                String what = "the response of targetId '" + operation.targetId() + "'";
                type = location.getOrDefault("type",
                        hasResource ? read(() -> ResourceContent.resourceType(body), what) : null);
                id = location.getOrDefault("id", hasResource ? read(() -> ResourceContent.id(body), what) : null);
                version = location.getOrDefault("version",
                        hasResource ? read(() -> ResourceContent.versionId(body), what) : null);
                if (version == null) {
                    version = response.headers().first("ETag").map(RequestFactory::versionOfETag).orElse(null);
                }
            }
            case Source.Request request -> throw new TestScriptException("targetId '" + operation.targetId()
                    + "' is a request (requestId); use the responseId of that operation to address what it created");
        }
        if (operation.resource() != null) {
            type = operation.resource();
        }
        if (type == null || id == null) {
            throw new TestScriptException("targetId '" + operation.targetId()
                    + "' has no resource type and id (no Location header and no resource in the body)");
        }
        String url = base + "/" + type + "/" + id;
        return switch (operation.type()) {
            case VREAD -> {
                if (version == null) {
                    throw new TestScriptException("vread needs a version, but targetId '" + operation.targetId()
                            + "' has none (no _history in Location, no meta.versionId, no ETag)");
                }
                yield url + "/_history/" + version;
            }
            case HISTORY -> url + "/_history";
            case null, default -> url;
        };
    }

    private static String content(Operation operation) {
        return "the content of sourceId '" + operation.sourceId() + "'";
    }

    /** Reads something from a body; content that is not what it claims to be is an error naming {@code what}. */
    private static <T> T read(Supplier<T> value, String what) {
        try {
            return value.get();
        } catch (IllegalArgumentException e) {
            throw new TestScriptException(what + " cannot be read: " + e.getMessage(), e);
        }
    }

    /**
     * {@code Accept} and {@code Content-Type} of the operation, unless a {@code requestHeader} sets them, then every
     * {@code requestHeader} – one that is repeated with each of its values. Those the HTTP client sets itself are left
     * out, so that the communication log does not show them; {@link TestScriptChecks#unsupportedWarnings} names them.
     */
    private HttpHeaders headers(Operation operation, Body body) {
        List<RequestHeader> own = operation.requestHeaders().stream()
                .filter(header -> !JdkHttpTransport.isSetByClient(header.field())).toList();
        Map<String, List<String>> headers = new LinkedHashMap<>();
        String accept = MediaTypes.expand(operation.accept());
        if (accept != null && !names(own, "Accept")) {
            headers.put("Accept", List.of(accept));
        }
        String contentType = MediaTypes.expand(operation.contentType());
        if (contentType == null && body != null && body.format() != ContentFormat.OTHER) {
            contentType = body.format().fhirMimeType();
        }
        if (contentType != null && body != null && !names(own, "Content-Type")) {
            headers.put("Content-Type", List.of(contentType));
        }
        for (RequestHeader header : own) {
            headers.computeIfAbsent(header.field(), field -> new ArrayList<>()).add(header.value());
        }
        return HttpHeaders.of(headers);
    }

    private static boolean names(List<RequestHeader> headers, String name) {
        return headers.stream().anyMatch(header -> header.field().equalsIgnoreCase(name));
    }

    private static URI uri(String url) {
        try {
            return new URI(url);
        } catch (URISyntaxException e) {
            throw new TestScriptException("Invalid request URL '" + url + "' (set encodeRequestUrl to encode it): "
                    + e.getMessage(), e);
        }
    }

    /**
     * The id of an instance URL {@code [base]/[type]/[id]} of a resource of {@code type}; {@code null} for any other
     * URL, e.g. {@code [base]/[type]?[search]}, or if {@code type} is {@code null}.
     */
    private static String instanceId(String url, String type) {
        Map<String, String> location = ResourceContent.parseLocation(url);
        return type != null && type.equals(location.get("type")) ? location.get("id") : null;
    }

    /** {@code W/"3"} -> {@code 3}. */
    private static String versionOfETag(String etag) {
        String value = etag.trim();
        if (value.startsWith("W/")) {
            value = value.substring(2);
        }
        value = value.replace("\"", "");
        return value.isEmpty() ? null : value;
    }
}
