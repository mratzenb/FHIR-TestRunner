package at.hl7.testing.runner.workbench.author;

import at.hl7.testing.runner.core.engine.ActionVocabulary;
import at.hl7.testing.runner.core.model.Body;
import at.hl7.testing.runner.core.model.FhirVersion;
import at.hl7.testing.runner.core.model.Operator;
import at.hl7.testing.runner.core.spi.FhirVersionRegistry;
import at.hl7.testing.runner.workbench.author.StructureSchema.CheckSpec;
import at.hl7.testing.runner.workbench.author.StructureSchema.FieldSpec;
import at.hl7.testing.runner.workbench.author.StructureSchema.OperationSpec;
import at.hl7.testing.runner.workbench.common.WorkbenchException;
import at.hl7.testing.runner.workbench.suite.Suites;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.util.DefaultIndenter;
import com.fasterxml.jackson.core.util.DefaultPrettyPrinter;
import com.fasterxml.jackson.core.util.Separators;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import jakarta.annotation.Nonnull;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * The structured editor of a TestScript, as a service (ADR-0034, ADR-0028 P4): the operations and assertions of a TestScript as parts a
 * form can be drawn from, and edits <b>by the path of an element</b> that change the text and nothing else. The runner's model is not
 * used to write – it holds only what the runner executes, and a TestScript written from it would lose the rest (ADR-0033) – so what a
 * TestScript has that this editor does not know stays in the file, and is listed as <em>others</em> of its action.
 *
 * <p><b>The rules are the runner's.</b> What an assertion can check and with which operators, what an operation needs, come from
 * {@link ActionVocabulary} of the core; what an element is called and how it is written in a version is the specification's, pinned by
 * a test that reads what is written with the version modules. An edit that makes a TestScript the runner would refuse is still made –
 * the check of the editor says so, with the place – but the editor offers only what the runner accepts.
 *
 * <p>JSON only: a TestScript in XML is described as not editable, with the reason. What is written is JSON with two spaces of indent,
 * the order of the elements kept; a person's layout of the file is not.
 */
public final class TestScriptStructure {

    static final String OPERATION_CODES = "http://terminology.hl7.org/CodeSystem/testscript-operation-codes";

    private static final ObjectMapper JSON = new ObjectMapper().enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
            .disable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
    private static final DefaultPrettyPrinter PRINTER = new DefaultPrettyPrinter()
            .withSeparators(Separators.createDefaultInstance().withObjectFieldValueSpacing(Separators.Spacing.AFTER))
            .withObjectIndenter(new DefaultIndenter("  ", "\n")).withArrayIndenter(new DefaultIndenter("  ", "\n"));

    private static final Pattern TEST = Pattern.compile("test\\[(\\d{1,4})]");
    private static final Pattern ACTION = Pattern.compile("(setup|teardown|test\\[\\d{1,4}])\\.action\\[(\\d{1,4})]");
    private static final int MAX_ACTIONS = 5000;

    private static final List<String> HTTP_METHODS = List.of("delete", "get", "options", "patch", "post", "put", "head");
    private static final List<String> MEDIA = List.of("json", "xml", "ttl", "none");
    /** {@code assert-response-code-types} of R4: twelve codes. */
    private static final List<String> RESPONSE_CODES_R4 = List.of("okay", "created", "noContent", "notModified", "bad", "forbidden",
            "notFound", "methodNotAllowed", "conflict", "gone", "preconditionFailed", "unprocessable");
    /** {@code http-response-codes} of R5: every status of HTTP, by name – a code of R4 that is not here ({@code bad}) is refused. */
    private static final List<String> RESPONSE_CODES_R5 = List.of("continue", "switchingProtocols", "okay", "created", "accepted",
            "nonAuthoritativeInformation", "noContent", "resetContent", "partialContent", "multipleChoices", "movedPermanently",
            "found", "seeOther", "notModified", "useProxy", "temporaryRedirect", "permanentRedirect", "badRequest", "unauthorized",
            "paymentRequired", "forbidden", "notFound", "methodNotAllowed", "notAcceptable", "proxyAuthenticationRequired",
            "requestTimeout", "conflict", "gone", "lengthRequired", "preconditionFailed", "contentTooLarge", "uriTooLong",
            "unsupportedMediaType", "rangeNotSatisfiable", "expectationFailed", "misdirectedRequest", "unprocessableContent",
            "upgradeRequired", "internalServerError", "notImplemented", "badGateway", "serviceUnavailable", "gatewayTimeout",
            "httpVersionNotSupported");
    private static final Set<String> TEST_FIELDS = Set.of("id", "name", "description");

    private final Suites suites;
    private final FhirVersionRegistry versions;

    public TestScriptStructure(@Nonnull Suites suites, @Nonnull FhirVersionRegistry versions) {
        this.suites = suites;
        this.versions = versions;
    }

    // ---- the schema

    /**
     * What an operation and an assertion can hold in the version.
     *
     * @param version {@code R4}, {@code R5}
     * @throws WorkbenchException {@code validation} for a version that is none
     */
    @Nonnull
    public StructureSchema schema(@Nonnull String version) {
        try {
            return schema(FhirVersion.parse(version));
        } catch (IllegalArgumentException e) {
            throw WorkbenchException.invalid(e.getMessage());
        }
    }

    /** What an operation and an assertion can hold in the version. */
    @Nonnull
    public StructureSchema schema(@Nonnull FhirVersion version) {
        List<FieldSpec> operation = List.of(
                new FieldSpec("type", "Type", "What the request does. Another code than these is written as it is.", "coding",
                        ActionVocabulary.operations().stream().map(ActionVocabulary.OperationKind::code).toList(), "none", false),
                text("resource", "Resource type", "The resource type of the request address, e.g. Patient", false),
                text("label", "Label", "A label for the log", true),
                text("description", "Description", "What the operation is for", true),
                new FieldSpec("accept", "Accept", "What the request asks the server to answer with", "code", MEDIA, "none", false),
                new FieldSpec("contentType", "Content type", "What the body is", "code", MEDIA, "none", false),
                new FieldSpec("destination", "Destination", "The index of the server that gets the request, for TestScripts for"
                        + " several servers", "integer", List.of(), "none", true),
                new FieldSpec("encodeRequestUrl", "Encode the address", "Whether the address is percent-encoded", "boolean",
                        List.of(), "none", true),
                new FieldSpec("method", "Method", "The HTTP method, if the type does not say it", "code", HTTP_METHODS, "none", true),
                new FieldSpec("origin", "Origin", "The index of the client that sends it; this runner plays every one", "integer",
                        List.of(), "none", true),
                text("params", "Parameters", "The path and query after the resource type, e.g. /123 or ?name=x", false),
                text("requestId", "Keep the request as", "An id to refer to the request as it was sent", true),
                text("responseId", "Keep the response as", "An id to refer to the response by", false),
                new FieldSpec("sourceId", "Send the body of", "The fixture or kept response whose content is sent", "string",
                        List.of(), "ids", false),
                new FieldSpec("targetId", "Address of", "The fixture or kept response whose type, id and version make the address",
                        "string", List.of(), "ids", false),
                text("url", "Full address", "The whole address; it replaces everything else that makes one", true));
        List<FieldSpec> assertion = new ArrayList<>(List.of(
                text("label", "Label", "A label for the log", true),
                text("description", "Description", "What the assertion says", true),
                new FieldSpec("direction", "Direction", "Whether it is the response or the request that is checked", "code",
                        List.of("response", "request"), "none", true),
                new FieldSpec("compareToSourceId", "Compare to", "The fixture or kept response the expected value is taken from; the"
                        + " specification wants an expression or a path on it too – the one together with exactly one of the others, or"
                        + " none of the three", "string", List.of(), "ids", false),
                text("compareToSourceExpression", "Expression on it", "A FHIRPath expression evaluated on what it is compared to;"
                        + " needs compareToSourceId", false),
                text("compareToSourcePath", "Path on it", "An XPath or JSONPath evaluated on what it is compared to; needs"
                        + " compareToSourceId, and not together with an expression", true),
                new FieldSpec("operator", "Operator", "How the value found is compared with the expected one", "code",
                        operators(), "none", false),
                text("value", "Expected value", "What it is compared with", false),
                new FieldSpec("sourceId", "Check", "The fixture or kept response that is checked; the last response if none", "string",
                        List.of(), "ids", false),
                new FieldSpec("warningOnly", "Only a warning", "Whether a failure is reported as a warning", "boolean", List.of(),
                        "none", false)));
        if (version == FhirVersion.R5) {
            assertion.add(new FieldSpec("stopTestOnFail", "Stop the test on a failure", "Whether a failure ends the test", "boolean",
                    List.of(), "none", false));
        }
        List<CheckSpec> checks = ActionVocabulary.checks().stream().map(kind -> check(kind, version)).toList();
        List<OperationSpec> operations = ActionVocabulary.operations().stream().map(kind -> new OperationSpec(kind.code(),
                OPERATION_LABELS.getOrDefault(kind.code(), kind.code()), kind.defaultMethod() == null ? null
                : kind.defaultMethod().name(), kind.needsSource(), kind.needsResource(), kind.fixedUrl(), kind.allowsTargetId(),
                kind.allowsParams())).toList();
        return new StructureSchema(version.name(), operation, assertion, checks, operations, operators(), Map.of("type", "read"),
                Map.of("responseCode", "200"));
    }

    private static FieldSpec text(String name, String label, String description, boolean advanced) {
        return new FieldSpec(name, label, description, "string", List.of(), "none", advanced);
    }

    private static List<String> operators() {
        return Arrays.stream(Operator.values()).filter(o -> o != Operator.MANUAL_EVAL).map(Operator::code).toList();
    }

    private static final Map<String, String> OPERATION_LABELS = Map.ofEntries(Map.entry("read", "read – GET [type]/[id]"),
            Map.entry("vread", "vread – GET [type]/[id]/_history/[version]"), Map.entry("update", "update – PUT [type]/[id]"),
            Map.entry("patch", "patch – PATCH [type]/[id]"), Map.entry("delete", "delete – DELETE [type]/[id]"),
            Map.entry("history", "history – GET …/_history"), Map.entry("create", "create – POST [type]"),
            Map.entry("search", "search – GET [type]?…"), Map.entry("capabilities", "capabilities – GET [base]/metadata"),
            Map.entry("transaction", "transaction – POST [base]"), Map.entry("batch", "batch – POST [base]"),
            Map.entry("operation", "operation – POST …/$name"));

    /** What a kind of check is called and how its value is written. */
    private record CheckInfo(String label, String description, String type, List<String> choices, String refers,
                             String example) {
    }

    private static final Map<String, CheckInfo> CHECKS = Map.ofEntries(
            Map.entry("contentType", new CheckInfo("The content type is", "The Content-Type header of the response", "string",
                    List.of(), "none", "application/fhir+json")),
            Map.entry("expression", new CheckInfo("A FHIRPath expression", "A FHIRPath expression evaluated on the response or a"
                    + " fixture", "string", List.of(), "none", "id")),
            Map.entry("headerField", new CheckInfo("A header", "The name of a response header, compared with the expected value",
                    "string", List.of(), "none", "Content-Type")),
            Map.entry("minimumId", new CheckInfo("Contains the fixture", "The response contains at least the content of a fixture",
                    "string", List.of(), "ids", "")),
            Map.entry("navigationLinks", new CheckInfo("Has the paging links", "Whether a Bundle has its first, last and next links",
                    "boolean", List.of(), "none", "true")),
            Map.entry("path", new CheckInfo("An XPath or JSONPath", "An XPath (XML) or JSONPath (JSON) evaluated on the response or"
                    + " a fixture", "string", List.of(), "none", "$.id")),
            Map.entry("requestMethod", new CheckInfo("The request method", "The method of a request that the system under test"
                    + " received", "code", HTTP_METHODS, "none", "get")),
            Map.entry("requestURL", new CheckInfo("The request address", "The address of a request that the system under test"
                    + " received", "string", List.of(), "none", "/")),
            Map.entry("resource", new CheckInfo("The body is a", "The resource type of the response body", "string", List.of(),
                    "none", "Patient")),
            Map.entry("response", new CheckInfo("The status is", "The response status as a code of the specification; the codes"
                    + " of R4 and R5 differ", "code", List.of(), "none", "okay")),
            Map.entry("responseCode", new CheckInfo("The status code is", "The response status as a number, e.g. 201; a list with"
                    + " in", "string", List.of(), "none", "200")),
            Map.entry("validateProfileId", new CheckInfo("Conforms to the profile", "The id of a profile the TestScript declares;"
                    + " the response is validated against it", "string", List.of(), "profiles", "")));

    private static CheckSpec check(ActionVocabulary.CheckKind kind, FhirVersion version) {
        CheckInfo info = CHECKS.get(kind.name());
        if (info == null) {
            throw new IllegalStateException("The runner has a check '" + kind.name() + "' that the editor has no words for");
        }
        List<String> choices = kind.name().equals("response") ? version == FhirVersion.R4 ? RESPONSE_CODES_R4 : RESPONSE_CODES_R5
                : info.choices();
        String example = kind.name().equals("response") ? "okay" : info.example();
        return new CheckSpec(kind.name(), info.label(), info.description(), info.type(), choices, info.refers(), example,
                kind.operators().stream().map(Operator::code).toList(), kind.comparesWithValue(), kind.supported(),
                kind.unsupportedReason());
    }

    // ---- describing and editing

    /**
     * Applies the edits to the text, then describes it.
     *
     * @param suite the suite the TestScript is of, for the FHIR version it pins
     * @throws WorkbenchException {@code validation} if an edit cannot be made – which refuses all of them –, {@code not-found} for a
     *                            suite that does not exist
     */
    @Nonnull
    public Structure describe(@Nonnull String suite, @Nonnull StructureRequest request) {
        FhirVersion pinned = suites.folders(suite).pinned();
        String text = request.text();
        boolean xml = text.stripLeading().startsWith("<");
        FhirVersion version = version(pinned, text, xml);
        if (xml) {
            refuseEdits(request, "A TestScript in XML is edited as text");
            return notEditable(version, "xml", text, "A TestScript in XML is edited as text: the structured editor changes JSON, by"
                    + " the path of an element, and does not rewrite the layout of an XML file.");
        }
        JsonNode root;
        try {
            root = JSON.readTree(text);
        } catch (JsonProcessingException e) {
            refuseEdits(request, "The text is not JSON");
            return notEditable(version, "json", text, "The text is not JSON, so there are no parts to show: " + e.getOriginalMessage());
        }
        if (!(root instanceof ObjectNode script) || !"TestScript".equals(script.path("resourceType").asText(null))) {
            refuseEdits(request, "The text is not a TestScript");
            return notEditable(version, "json", text, "The text is not a TestScript (it has no resourceType TestScript).");
        }
        StructureSchema schema = schema(version);
        String edited = text;
        if (!request.edits().isEmpty()) {
            List<String> problems = new ArrayList<>();
            for (int i = 0; i < request.edits().size(); i++) {
                try {
                    apply(script, request.edits().get(i), schema);
                } catch (EditException e) {
                    problems.add("Edit " + (i + 1) + " (" + request.edits().get(i).op() + "): " + e.getMessage());
                    break;
                }
            }
            if (!problems.isEmpty()) {
                throw WorkbenchException.invalid(problems);
            }
            edited = write(script);
        }
        return new Structure(version.name(), "json", edited, true, null, sections(script, schema), ids(script),
                profileIds(script));
    }

    private FhirVersion version(FhirVersion pinned, String text, boolean xml) {
        if (pinned != null) {
            return pinned;
        }
        return versions.detect(Body.of(text, xml ? "application/fhir+xml" : "application/fhir+json"))
                .map(detection -> detection.support().version()).orElse(FhirVersion.R4);
    }

    private static Structure notEditable(FhirVersion version, String format, String text, String reason) {
        return new Structure(version.name(), format, text, false, reason, List.of(), List.of(), List.of());
    }

    private static void refuseEdits(StructureRequest request, String why) {
        if (!request.edits().isEmpty()) {
            throw WorkbenchException.invalid(why + ", so it cannot be edited by the path of an element: change the text");
        }
    }

    private static String write(ObjectNode script) {
        try {
            return JSON.writer(PRINTER).writeValueAsString(script) + "\n";
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("A TestScript could not be written: " + e.getMessage(), e);
        }
    }

    // ---- the description

    private List<StructurePart> sections(ObjectNode script, StructureSchema schema) {
        List<StructurePart> sections = new ArrayList<>();
        sections.add(new StructurePart("setup", "setup", null, null, true, actions(script.path("setup").path("action"), "setup", schema)));
        JsonNode tests = script.path("test");
        for (int i = 0; i < tests.size(); i++) {
            JsonNode test = tests.get(i);
            String path = "test[" + i + "]";
            sections.add(new StructurePart("test", path, text(test, "name"), text(test, "description"), true,
                    actions(test.path("action"), path, schema)));
        }
        sections.add(new StructurePart("teardown", "teardown", null, null, false, actions(script.path("teardown").path("action"),
                "teardown", schema)));
        return sections;
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        return value == null || !value.isValueNode() ? null : value.asText();
    }

    private List<StructureAction> actions(JsonNode list, String part, StructureSchema schema) {
        List<StructureAction> actions = new ArrayList<>();
        for (int i = 0; i < list.size(); i++) {
            JsonNode action = list.get(i);
            String path = part + ".action[" + i + "]";
            if (action.has("operation") && action.get("operation") instanceof ObjectNode operation) {
                actions.add(describe(path, "operation", operation, schema.operation(), List.of(), summaryOf(operation, null)));
            } else if (action.has("assert") && action.get("assert") instanceof ObjectNode assertion) {
                actions.add(describe(path, "assert", assertion, schema.assertion(), checkNames(schema), summaryOf(null, assertion)));
            } else {
                actions.add(new StructureAction(path, "unknown", "An action that is neither an operation nor an assertion", List.of(),
                        names(action)));
            }
        }
        return actions;
    }

    private static List<String> checkNames(StructureSchema schema) {
        return schema.checks().stream().map(CheckSpec::name).toList();
    }

    private static StructureAction describe(String path, String kind, ObjectNode body, List<FieldSpec> specs, List<String> checks,
                                   String summary) {
        List<StructureField> fields = new ArrayList<>();
        Set<String> known = new LinkedHashSet<>();
        if (kind.equals("assert")) {
            for (String check : checks) { // the check first: it is what the assertion is
                if (body.has(check)) {
                    fields.add(new StructureField(check, show(body.get(check))));
                    known.add(check);
                }
            }
        }
        for (FieldSpec spec : specs) {
            if (body.has(spec.name())) {
                fields.add(new StructureField(spec.name(), show(spec.type().equals("coding") ? body.get(spec.name()).path("code")
                        : body.get(spec.name()))));
                known.add(spec.name());
            }
        }
        List<String> others = names(body).stream().filter(n -> !known.contains(n)).toList();
        return new StructureAction(path, kind, summary, fields, others);
    }

    private static List<String> names(JsonNode node) {
        List<String> names = new ArrayList<>();
        node.fieldNames().forEachRemaining(names::add);
        return names;
    }

    private static String show(JsonNode value) {
        return value == null || value.isMissingNode() || value.isNull() ? "" : value.isValueNode() ? value.asText() : value.toString();
    }

    private static String summaryOf(ObjectNode operation, ObjectNode assertion) {
        if (operation != null) {
            String type = show(operation.path("type").path("code"));
            return String.join(" ", Stream.of(type.isEmpty() ? "operation" : type, show(operation.get("resource")),
                    show(operation.get("params")), operation.has("targetId") ? "of " + show(operation.get("targetId")) : "",
                    operation.has("sourceId") ? "with " + show(operation.get("sourceId")) : "").filter(s -> !s.isBlank()).toList());
        }
        for (ActionVocabulary.CheckKind kind : ActionVocabulary.checks()) {
            if (assertion.has(kind.name())) {
                String operator = show(assertion.get("operator"));
                String value = show(assertion.get("value"));
                CheckInfo info = CHECKS.get(kind.name());
                return String.join(" ", Stream.of(info == null ? kind.name() : info.label(), show(assertion.get(kind.name())),
                        operator, value).filter(s -> !s.isBlank()).toList());
            }
        }
        return "An assertion with no check";
    }

    private static List<String> ids(ObjectNode script) {
        Set<String> ids = new LinkedHashSet<>();
        script.path("fixture").forEach(f -> addIfText(ids, f.get("id")));
        List<JsonNode> lists = new ArrayList<>();
        lists.add(script.path("setup").path("action"));
        script.path("test").forEach(test -> lists.add(test.path("action")));
        lists.add(script.path("teardown").path("action"));
        for (JsonNode list : lists) {
            list.forEach(action -> {
                addIfText(ids, action.path("operation").get("responseId"));
                addIfText(ids, action.path("operation").get("requestId"));
            });
        }
        return List.copyOf(ids);
    }

    private static List<String> profileIds(ObjectNode script) {
        Set<String> ids = new LinkedHashSet<>();
        script.path("profile").forEach(p -> addIfText(ids, p.get("id"))); // R4: a Reference with an id
        script.path("_profile").forEach(p -> addIfText(ids, p.get("id"))); // R5: the id of the canonical
        return List.copyOf(ids);
    }

    private static void addIfText(Set<String> ids, JsonNode id) {
        if (id != null && id.isTextual() && !id.asText().isBlank()) {
            ids.add(id.asText());
        }
    }

    // ---- the edits

    /** An edit that cannot be made, with the reason. */
    private static final class EditException extends RuntimeException {

        EditException(String message) {
            super(message);
        }
    }

    private void apply(ObjectNode script, StructureEdit edit, StructureSchema schema) {
        switch (edit.op()) {
            case "set" -> set(script, edit, schema, false);
            case "clear" -> set(script, edit, schema, true);
            case "add-action" -> addAction(script, edit, schema);
            case "remove-action" -> {
                Located action = action(script, required(edit.path(), "path"));
                action.list().remove(action.index());
            }
            case "move-action" -> {
                Located action = action(script, required(edit.path(), "path"));
                move(action.list(), action.index(), required(edit.index(), "index"));
            }
            case "add-test" -> addTest(script, edit);
            case "remove-test" -> {
                ArrayNode tests = tests(script);
                tests.remove(testIndex(tests, required(edit.path(), "path")));
            }
            case "move-test" -> {
                ArrayNode tests = tests(script);
                move(tests, testIndex(tests, required(edit.path(), "path")), required(edit.index(), "index"));
            }
            default -> throw new EditException("'" + edit.op() + "' is not an edit; there are set, clear, add-action, remove-action,"
                    + " move-action, add-test, remove-test and move-test");
        }
    }

    private static <T> T required(T value, String name) {
        if (value == null || value instanceof String text && text.isBlank()) {
            throw new EditException("it needs '" + name + "'");
        }
        return value;
    }

    private void set(ObjectNode script, StructureEdit edit, StructureSchema schema, boolean clear) {
        String path = required(edit.path(), "path");
        String name = required(edit.name(), "name");
        String value = clear || edit.value() == null ? "" : edit.value();
        if (TEST.matcher(path).matches()) {
            if (!TEST_FIELDS.contains(name)) {
                throw new EditException("a test has " + TEST_FIELDS + ", not '" + name + "'");
            }
            ArrayNode tests = tests(script);
            ObjectNode test = (ObjectNode) tests.get(testIndex(tests, path));
            if (value.isEmpty()) {
                test.remove(name);
            } else {
                test.put(name, value);
            }
            return;
        }
        setValue(action(script, path), name, value, schema);
    }

    /** Sets or, if {@code value} is empty, removes an element of an action, as the type of the element says it is written. */
    private static void setValue(Located located, String name, String value, StructureSchema schema) {
        List<FieldSpec> specs = located.kind().equals("operation") ? schema.operation() : schema.assertion();
        FieldSpec spec = specs.stream().filter(s -> s.name().equals(name)).findFirst().orElse(null);
        CheckSpec check = located.kind().equals("assert") ? schema.checks().stream().filter(c -> c.name().equals(name)).findFirst()
                .orElse(null) : null;
        if (spec == null && check == null) {
            throw new EditException("an " + located.kind() + " in FHIR " + schema.version() + " has no element '" + name
                    + "' that this editor edits: change it in the text");
        }
        ObjectNode body = located.body();
        if (value.isEmpty()) {
            body.remove(name);
            return;
        }
        String type = spec != null ? spec.type() : check.type();
        if (check != null) { // an assertion has exactly one check (tst-5, tst-6): the new one replaces the old
            schema.checks().stream().map(CheckSpec::name).filter(n -> !n.equals(name)).forEach(body::remove);
        }
        switch (type) {
            case "boolean" -> {
                if (!value.equals("true") && !value.equals("false")) {
                    throw new EditException("'" + name + "' is true or false, not '" + value + "'");
                }
                body.put(name, Boolean.parseBoolean(value));
            }
            case "integer" -> {
                try {
                    body.put(name, Integer.parseInt(value.trim()));
                } catch (NumberFormatException e) {
                    throw new EditException("'" + name + "' is a whole number, not '" + value + "'");
                }
            }
            case "coding" -> {
                ObjectNode coding = body.get(name) instanceof ObjectNode existing ? existing : body.putObject(name);
                if (!coding.has("system")) {
                    coding.put("system", OPERATION_CODES);
                }
                coding.put("code", value);
            }
            default -> body.put(name, value);
        }
    }

    private void addAction(ObjectNode script, StructureEdit edit, StructureSchema schema) {
        String part = required(edit.path(), "path");
        String kind = required(edit.kind(), "kind");
        if (!kind.equals("operation") && !kind.equals("assert")) {
            throw new EditException("an action is an operation or an assert, not '" + kind + "'");
        }
        if (part.equals("teardown") && kind.equals("assert")) {
            throw new EditException("the teardown holds operations only: an assertion belongs to the setup or a test");
        }
        ArrayNode list = actionList(script, part, true);
        if (list.size() >= MAX_ACTIONS) {
            throw new EditException("there are " + MAX_ACTIONS + " actions already");
        }
        int index = edit.index() == null ? list.size() : edit.index();
        if (index < 0 || index > list.size()) {
            throw new EditException("the position " + index + " is not 0 to " + list.size());
        }
        ObjectNode action = JSON.createObjectNode();
        ObjectNode body = action.putObject(kind);
        if (kind.equals("operation")) {
            body.put("encodeRequestUrl", true);
        } else {
            body.put("warningOnly", false);
        }
        list.insert(index, action);
        // what it starts with goes through the same rules as a single value: nothing is written that a field would refuse
        Located located = new Located(list, index, kind, body);
        for (Map.Entry<String, String> field : edit.fields().entrySet()) {
            setValue(located, field.getKey(), field.getValue(), schema);
        }
    }

    private void addTest(ObjectNode script, StructureEdit edit) {
        ArrayNode tests = tests(script);
        if (tests.size() >= MAX_ACTIONS) {
            throw new EditException("there are " + MAX_ACTIONS + " tests already");
        }
        ObjectNode test = JSON.createObjectNode();
        String name = required(edit.name(), "name");
        test.put("name", name);
        test.putArray("action");
        int index = edit.index() == null ? tests.size() : edit.index();
        if (index < 0 || index > tests.size()) {
            throw new EditException("the position " + index + " is not 0 to " + tests.size());
        }
        tests.insert(index, test);
    }

    private static ArrayNode tests(ObjectNode script) {
        JsonNode tests = script.get("test");
        if (tests instanceof ArrayNode array) {
            return array;
        }
        if (tests != null && !tests.isNull()) {
            throw new EditException("'test' of the TestScript is not a list");
        }
        return script.putArray("test");
    }

    private static int testIndex(ArrayNode tests, String path) {
        Matcher matcher = TEST.matcher(path);
        if (!matcher.matches()) {
            throw new EditException("'" + path + "' is not a test: tests are test[0], test[1], …");
        }
        int index = Integer.parseInt(matcher.group(1));
        if (index >= tests.size()) {
            throw new EditException("there is no " + path + ": the TestScript has " + tests.size() + " test"
                    + (tests.size() == 1 ? "" : "s"));
        }
        return index;
    }

    /** An action found by its path. */
    private record Located(ArrayNode list, int index, String kind, ObjectNode body) {
    }

    private static Located action(ObjectNode script, String path) {
        Matcher matcher = ACTION.matcher(path);
        if (!matcher.matches()) {
            throw new EditException("'" + path + "' is not an action: they are setup.action[0], test[1].action[2], teardown.action[0]");
        }
        ArrayNode list = actionList(script, matcher.group(1), false);
        int index = Integer.parseInt(matcher.group(2));
        if (list == null || index >= list.size()) {
            throw new EditException("there is no " + path);
        }
        JsonNode action = list.get(index);
        for (String kind : List.of("operation", "assert")) {
            if (action.get(kind) instanceof ObjectNode body) {
                return new Located(list, index, kind, body);
            }
        }
        throw new EditException(path + " is neither an operation nor an assertion");
    }

    /** The {@code action} list of setup, teardown or a test; made if {@code create}. */
    private static ArrayNode actionList(ObjectNode script, String part, boolean create) {
        ObjectNode holder;
        if (part.equals("setup") || part.equals("teardown")) {
            JsonNode node = script.get(part);
            if (node == null || node.isNull()) {
                if (!create) {
                    return null;
                }
                holder = script.putObject(part);
            } else if (node instanceof ObjectNode object) {
                holder = object;
            } else {
                throw new EditException("'" + part + "' of the TestScript is not an object");
            }
        } else {
            ArrayNode tests = tests(script);
            holder = (ObjectNode) tests.get(testIndex(tests, part));
        }
        JsonNode list = holder.get("action");
        if (list instanceof ArrayNode array) {
            return array;
        }
        if (list != null && !list.isNull()) {
            throw new EditException("'action' of " + part + " is not a list");
        }
        return create ? holder.putArray("action") : null;
    }

    private static void move(ArrayNode list, int from, int to) {
        if (to < 0 || to >= list.size()) {
            throw new EditException("the position " + to + " is not 0 to " + (list.size() - 1));
        }
        JsonNode node = list.remove(from);
        list.insert(to, node);
    }
}
