package at.hl7.testing.runner.workbench.generate;

import at.hl7.testing.runner.core.model.Action;
import at.hl7.testing.runner.core.model.ContentFormat;
import at.hl7.testing.runner.core.model.FhirVersion;
import at.hl7.testing.runner.core.model.FixtureDefinition;
import at.hl7.testing.runner.core.model.HttpMethod;
import at.hl7.testing.runner.core.model.Operation;
import at.hl7.testing.runner.core.model.TestDefinition;
import at.hl7.testing.runner.core.model.TestScript;
import at.hl7.testing.runner.core.model.VariableDefinition;
import at.hl7.testing.runner.core.spi.AuthoringInfo;
import at.hl7.testing.runner.core.spi.FhirVersionRegistry;
import at.hl7.testing.runner.core.spi.FhirVersionSupport;
import at.hl7.testing.runner.core.spi.TestScriptFormatException;
import at.hl7.testing.runner.workbench.generator.Artifact;
import at.hl7.testing.runner.workbench.generator.ExchangeData;
import at.hl7.testing.runner.workbench.generator.GenerationContext;
import at.hl7.testing.runner.workbench.generator.GenerationException;
import at.hl7.testing.runner.workbench.generator.GenerationRequest;
import at.hl7.testing.runner.workbench.generator.GenerationResult;
import at.hl7.testing.runner.workbench.generator.Generator;
import at.hl7.testing.runner.workbench.generator.GeneratorInfo;
import at.hl7.testing.runner.workbench.generator.GeneratorOption;
import at.hl7.testing.runner.workbench.generator.TargetKind;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import jakarta.annotation.Nonnull;

import java.time.Clock;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The generator of this repository that turns <b>an exchange</b> into a TestScript and the fixture it sends (ADR-0034): the
 * request becomes an operation – method, resource type, parameters, {@code accept} –, its body a fixture written to
 * {@code Example_Instances/<Type>-<id>.json}, and the assertions the author chose from the suggestions of
 * {@link ExchangeSuggestions} follow. The TestScript is written by the encoder of the FHIR version, so what is read back is what
 * was meant.
 *
 * <p>Deterministic: the same exchange and options give the same result. It reads, with <em>no credential and no URL</em>,
 * exactly what the request carries (ADR-0037). What it assumed, skipped or dropped is in the notes. Takes one exchange.
 */
public final class ExchangeGenerator implements Generator {

    /** The id of this generator. */
    public static final String ID = "exchange";

    static final String VERSION = "1.0";
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Pattern XML_ROOT = Pattern.compile("<(?:[A-Za-z0-9]+:)?([A-Z][A-Za-z]*)[\\s>/]");
    private static final Pattern XML_ID = Pattern.compile("<id\\s+value=\"([^\"]+)\"");
    private static final Pattern TYPE = Pattern.compile("[A-Z][A-Za-z]+");

    private final FhirVersionRegistry versions;
    private final Clock clock;

    public ExchangeGenerator(@Nonnull FhirVersionRegistry versions, @Nonnull Clock clock) {
        this.versions = versions;
        this.clock = clock;
    }

    @Override
    @Nonnull
    public GeneratorInfo info() {
        return new GeneratorInfo(ID, "From an exchange", "Turns a request and its response into a TestScript: the request"
                + " becomes an operation, its body a fixture, and the assertions you choose check the response.", VERSION,
                Set.of(TargetKind.EXCHANGE), Set.of(FhirVersion.values()), List.of(
                new GeneratorOption("name", "Name", "The name of the TestScript, letters, digits and '-'; made from the"
                        + " method, the resource type and the status if empty.", GeneratorOption.OptionType.STRING, null,
                        List.of(), false),
                new GeneratorOption("assertions", "Assertions", "The ids of the suggestions to turn into assertions, one"
                        + " per line; only the status unless you choose more.", GeneratorOption.OptionType.TEXT,
                        ExchangeSuggestions.STATUS, List.of(), false),
                new GeneratorOption("fixtureSource", "Fixture from", "Where the fixture comes from: the body of the request"
                        + " (auto: if it sends one), the body of the response, or none.",
                        GeneratorOption.OptionType.CHOICE, "auto", List.of("auto", "request", "response", "none"), false),
                new GeneratorOption("dropServerAssigned", "Drop server-assigned content", "From a response body, drop"
                        + " meta.versionId, meta.lastUpdated and meta.source, which the server assigned.",
                        GeneratorOption.OptionType.BOOLEAN, "true", List.of(), false)), true, true);
    }

    @Override
    @Nonnull
    public GenerationResult generate(@Nonnull GenerationRequest request, @Nonnull GenerationContext context) {
        context.checkCancelled();
        if (request.target().kind() != TargetKind.EXCHANGE || request.target().exchanges().size() != 1) {
            throw new GenerationException("This generator takes exactly one exchange; "
                    + request.target().exchanges().size() + " were given. Choose one in the explorer");
        }
        ExchangeData data = request.target().exchanges().getFirst();
        FhirVersion version = request.version();
        FhirVersionSupport support = versions.get(version).orElseThrow(() -> new GenerationException(
                "There is no module for FHIR " + version));
        context.progress("Reading the exchange " + data.requestId(), 0.1);
        List<String> notes = new ArrayList<>();

        Mapped mapped = map(data, notes);
        String slug = slug(request.option("name", mapped.defaultName() + "-" + data.status()));
        context.checkCancelled();

        String source = request.option("fixtureSource", "auto");
        Fixture fixture = fixture(data, mapped, source, request.flag("dropServerAssigned", true), slug,
                request.existingNames(), notes);
        context.progress("Choosing the assertions", 0.4);

        Map<String, ExchangeSuggestions.Suggestion> suggestions = new LinkedHashMap<>();
        ExchangeSuggestions.of(data).forEach(s -> suggestions.put(s.id(), s));
        List<String> chosen = Arrays.stream(request.option("assertions", ExchangeSuggestions.STATUS).split("\\R"))
                .map(String::trim).filter(s -> !s.isEmpty()).distinct().toList();
        List<Action> actions = new ArrayList<>();
        List<VariableDefinition> variables = new ArrayList<>();
        boolean keepResponse = chosen.contains(ExchangeSuggestions.ID_VARIABLE);
        Operation.Builder operation = mapped.operation().description(data.method() + " " + data.path() + " ("
                + data.requestId() + ")");
        if (fixture != null) {
            operation.sourceId(fixture.id());
        }
        if (keepResponse) {
            operation.responseId("response");
        }
        actions.add(operation.build());
        for (String id : chosen) {
            ExchangeSuggestions.Suggestion suggestion = suggestions.get(id);
            if (suggestion == null) {
                throw new GenerationException("'" + id + "' is not one of the suggestions for this exchange ("
                        + suggestions.keySet() + ")");
            }
            if (suggestion.isVariable()) {
                String type = JsonNodes.text(data.responseBody(), "resourceType");
                variables.add(new VariableDefinition((type == null ? "resource" : type.substring(0, 1)
                        .toLowerCase(Locale.ROOT) + type.substring(1)) + "Id", null, "id", null, null, "response",
                        "The id the server gave the resource, kept to address it in later operations"));
            } else {
                actions.add(suggestion.assertion());
            }
        }
        if (chosen.stream().noneMatch(ExchangeSuggestions.STATUS::equals)) {
            notes.add("The status was not chosen: nothing checks that the request succeeded");
        }
        notes.add((actions.size() - 1) + " assertion" + (actions.size() == 2 ? "" : "s") + " – only what you chose;"
                + " the response of the exchange had more to say");
        context.checkCancelled();
        context.progress("Writing the TestScript for FHIR " + version, 0.7);

        TestScript.Builder script = TestScript.builder(version).id(slug).url("urn:workbench:testscript:" + slug)
                .name("Generated" + pascal(slug)).variables(variables)
                .tests(List.of(new TestDefinition(slug, data.method() + " " + mapped.describe() + " answers "
                        + data.status(), actions)));
        if (fixture != null) {
            script.fixtures(List.of(new FixtureDefinition(fixture.id(), false, false, fixture.reference())));
        }
        String description = "Generated by the workbench generator '" + ID + "' " + VERSION + " from the exchange "
                + data.requestId() + " (" + data.method() + " " + data.path() + " answered " + data.status() + ") on "
                + clock.instant() + ". It checks only the assertions that were chosen.";
        String text;
        try {
            text = support.writeTestScript(script.build(), AuthoringInfo.draft().withDate(clock.instant())
                    .withDescription(description)).text();
        } catch (TestScriptFormatException | UnsupportedOperationException e) {
            throw new GenerationException("The TestScript cannot be written for FHIR " + version + ": " + e.getMessage(),
                    e);
        }
        List<Artifact> artifacts = new ArrayList<>();
        artifacts.add(Artifact.testScript("testscript", "TestScript-" + slug + ".json", version, ContentFormat.JSON, text,
                List.of("The request " + data.method() + " " + data.path() + " is " + mapped.describe())));
        if (fixture != null) {
            artifacts.add(Artifact.fixture("fixture", fixture.file(), version, fixture.format(), fixture.text(),
                    fixture.notes()));
        }
        if (artifacts.size() > context.maxArtifacts()) {
            throw new GenerationException("The result has " + artifacts.size() + " artifacts, more than the limit of "
                    + context.maxArtifacts());
        }
        for (Artifact artifact : artifacts) {
            if (artifact.content().length() > context.maxArtifactCharacters()) {
                throw new GenerationException("The artifact " + artifact.name() + " has " + artifact.content().length()
                        + " characters, more than the limit of " + context.maxArtifactCharacters()
                        + "; choose another exchange or take no fixture from it (fixtureSource none)");
            }
        }
        context.progress("Done", 1.0);
        return new GenerationResult(artifacts, notes);
    }

    // ---- the request as an operation

    /** The operation a request is, before ids of fixtures and responses are set. */
    private record Mapped(Operation.Builder operation, String resourceType, boolean sendsBody, String defaultName,
                          String describe, String pathId) {
    }

    private Mapped map(ExchangeData data, List<String> notes) {
        HttpMethod method;
        try {
            method = HttpMethod.parse(data.method());
        } catch (IllegalArgumentException e) {
            throw new GenerationException("The method " + data.method() + " is not one the runner sends");
        }
        String path = data.path().startsWith("/") ? data.path().substring(1) : data.path();
        String query = "";
        int q = path.indexOf('?');
        if (q >= 0) {
            query = path.substring(q);
            path = path.substring(0, q);
        }
        String[] segments = path.isEmpty() ? new String[0] : path.split("/");
        Operation.Builder builder = Operation.builder();
        accept(builder, data);
        String type = segments.length > 0 && TYPE.matcher(segments[0]).matches() ? segments[0] : null;
        String code;
        String params = null;
        boolean sends = method.sendsBody();
        String pathId = null;
        if (segments.length == 0) {
            code = bundleType(data);
            sends = true;
            if (code == null) {
                throw unsupported(data);
            }
        } else if (segments.length == 1 && segments[0].equals("metadata") && method == HttpMethod.GET) {
            code = "capabilities";
        } else if (type == null) {
            throw unsupported(data);
        } else if (segments.length == 1) {
            code = method == HttpMethod.GET ? "search" : method == HttpMethod.POST ? "create" : null;
            params = code != null && code.equals("search") && !query.isEmpty() ? query : null;
        } else if (segments[1].startsWith("$")) {
            code = "operation";
            params = "/" + segments[1] + query;
        } else if (segments[1].equals("_history") && segments.length == 2 && method == HttpMethod.GET) {
            code = "history";
            params = "/_history" + query;
        } else if (segments.length == 2) {
            pathId = segments[1];
            code = switch (method) {
                case GET -> "read";
                case PUT -> "update";
                case DELETE -> "delete";
                case PATCH -> "patch";
                default -> null;
            };
            params = "/" + segments[1] + query;
        } else if (segments.length == 3 && segments[2].equals("_history") && method == HttpMethod.GET) {
            pathId = segments[1];
            code = "history";
            params = "/" + segments[1] + "/_history" + query;
        } else if (segments.length == 3 && segments[2].startsWith("$")) {
            pathId = segments[1];
            code = "operation";
            params = "/" + segments[1] + "/" + segments[2] + query;
        } else if (segments.length == 4 && segments[2].equals("_history") && method == HttpMethod.GET) {
            pathId = segments[1];
            code = "vread";
            params = "/" + segments[1] + "/_history/" + segments[3] + query;
        } else {
            throw unsupported(data);
        }
        if (code == null) {
            throw unsupported(data);
        }
        builder.type(code);
        if (type != null) {
            builder.resource(type);
        }
        if (params != null) {
            builder.params(params);
        }
        if (code.equals("operation") && method != HttpMethod.POST) {
            builder.method(method);
            notes.add("An operation is sent with POST unless the operation says otherwise; this one names " + method);
        }
        String name = (method.name().toLowerCase(Locale.ROOT) + "-" + (type == null ? code : type.toLowerCase(Locale.ROOT)));
        String describe = code + (type == null ? "" : " of " + type) + (params == null ? "" : " " + params);
        return new Mapped(builder, type, sends && !code.equals("operation") || sends && data.requestBody() != null,
                name, describe, pathId);
    }

    private static void accept(Operation.Builder builder, ExchangeData data) {
        data.requestHeader("Accept").ifPresent(accept -> builder.accept(shorthand(accept)));
        if (data.requestBody() != null) {
            data.requestHeader("Content-Type").ifPresent(contentType -> builder.contentType(shorthand(contentType)));
        }
    }

    private static String shorthand(String mediaType) {
        String bare = mediaType.contains(";") ? mediaType.substring(0, mediaType.indexOf(';')).trim() : mediaType.trim();
        return bare.equals("application/fhir+json") ? "json" : bare.equals("application/fhir+xml") ? "xml" : bare;
    }

    private static String bundleType(ExchangeData data) {
        String type = JsonNodes.text(data.requestBody(), "type");
        return "transaction".equals(type) ? "transaction" : "batch".equals(type) ? "batch" : null;
    }

    private static GenerationException unsupported(ExchangeData data) {
        return new GenerationException("This generator knows read, vread, search, create, update, patch, delete, history,"
                + " capabilities, transaction/batch and operations ($name) of a resource type, not '" + data.method() + " "
                + data.path() + "'. Write that TestScript by hand, or choose another exchange");
    }

    // ---- the fixture

    private record Fixture(String id, String reference, String file, ContentFormat format, String text,
                           List<String> notes) {
    }

    private Fixture fixture(ExchangeData data, Mapped mapped, String source, boolean drop, String slug,
                            Set<String> existingNames, List<String> notes) {
        boolean fromRequest = source.equals("request") || source.equals("auto") && mapped.sendsBody()
                && data.requestBody() != null;
        boolean fromResponse = source.equals("response");
        if (source.equals("none") || !fromRequest && !fromResponse) {
            if (mapped.sendsBody() && data.requestBody() != null && !source.equals("none")) {
                notes.add("The request sends a body, but no fixture was made from it");
            }
            return null;
        }
        String text = fromRequest ? data.requestBody() : data.responseBody();
        if (text == null || text.isBlank()) {
            notes.add("There is no " + (fromRequest ? "request" : "response") + " body to make a fixture of: none was made");
            return null;
        }
        List<String> fixtureNotes = new ArrayList<>();
        boolean xml = text.stripLeading().startsWith("<");
        String type = xml ? first(XML_ROOT, text) : JsonNodes.text(text, "resourceType");
        String id = xml ? first(XML_ID, text) : JsonNodes.text(text, "id");
        if (type == null) {
            type = mapped.defaultName().startsWith("patch") ? "JSONPatch" : mapped.resourceType() == null ? "Fixture"
                    : mapped.resourceType();
            fixtureNotes.add("The body has no resourceType (a patch document, perhaps): it is named " + type + "-… and is"
                    + " not validated");
        }
        if (fromResponse && drop) {
            if (xml) {
                fixtureNotes.add("meta.versionId, meta.lastUpdated and meta.source are not dropped from XML; remove them"
                        + " by hand if they are in the body");
            } else {
                String stripped = withoutServerAssigned(text);
                if (!stripped.equals(text)) {
                    fixtureNotes.add("Dropped what the server assigned: meta.versionId, meta.lastUpdated, meta.source");
                    text = stripped;
                }
            }
        }
        if (fromRequest) {
            fixtureNotes.add("The body of the request as it was sent");
        } else {
            fixtureNotes.add("The body of the response of " + data.requestId() + (drop && !xml ? ", without server-assigned"
                    + " meta" : ", as received"));
        }
        String base = id != null ? id : mapped.pathId() != null ? mapped.pathId() : "gen-" + slug;
        base = base.replaceAll("[^A-Za-z0-9.-]+", "-");
        if (id == null) {
            fixtureNotes.add("The resource has no id; it is called " + type + "/" + base + " here");
        }
        String stem = type + "-" + base;
        String candidate = stem;
        String extension = xml ? ".xml" : ".json";
        for (int n = 2; existingNames.contains(candidate + extension); n++) {
            candidate = stem + "-" + n;
        }
        String reference = type + "/" + candidate.substring(type.length() + 1);
        return new Fixture(type.toLowerCase(Locale.ROOT).equals("jsonpatch") ? "patch" : slugId(type), reference,
                candidate + extension, xml ? ContentFormat.XML : ContentFormat.JSON, text, fixtureNotes);
    }

    private static String slugId(String type) {
        return type.substring(0, 1).toLowerCase(Locale.ROOT) + type.substring(1);
    }

    private static String withoutServerAssigned(String text) {
        try {
            JsonNode root = JSON.readTree(text);
            if (root instanceof ObjectNode object && object.path("meta") instanceof ObjectNode meta) {
                meta.remove("versionId");
                meta.remove("lastUpdated");
                meta.remove("source");
                if (meta.isEmpty()) {
                    object.remove("meta");
                }
                return JSON.writerWithDefaultPrettyPrinter().writeValueAsString(object);
            }
        } catch (JsonProcessingException e) {
            // not JSON after all: left as it is
        }
        return text;
    }

    // ---- names

    private static String slug(String name) {
        String slug = name.trim().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-").replaceAll("^-+|-+$", "");
        if (slug.isEmpty()) {
            throw new GenerationException("The name '" + name + "' has no letters or digits to make a name of");
        }
        return slug.length() > 60 ? slug.substring(0, 60).replaceAll("-+$", "") : slug;
    }

    private static String pascal(String slug) {
        StringBuilder out = new StringBuilder();
        for (String part : slug.split("-")) {
            if (!part.isEmpty()) {
                out.append(Character.toUpperCase(part.charAt(0))).append(part.substring(1));
            }
        }
        return out.toString();
    }

    private static String first(Pattern pattern, String text) {
        Matcher matcher = pattern.matcher(text);
        return matcher.find() ? matcher.group(1) : null;
    }

    /** Reading one text value out of JSON, for what is only a hint. */
    private static final class JsonNodes {

        private JsonNodes() {
        }

        static String text(String json, String field) {
            if (json == null || !json.stripLeading().startsWith("{")) {
                return null;
            }
            try {
                JsonNode node = JSON.readTree(json).get(field);
                return node == null || !node.isValueNode() ? null : node.asText();
            } catch (JsonProcessingException e) {
                return null;
            }
        }
    }
}
