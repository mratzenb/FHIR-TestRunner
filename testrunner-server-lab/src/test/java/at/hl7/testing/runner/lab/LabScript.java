package at.hl7.testing.runner.lab;

import at.hl7.testing.runner.core.model.FhirVersion;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * A compact way to write a TestScript: the steps of an experiment as method calls, the result the same TestScript JSON a
 * hand-written file would be, run by the real runner ({@link Lab#run(LabScript)}). Which assertion looks at which
 * response, and so on, is decided by the runner, not by this class.
 *
 * <p>A script has no FHIR version until it is written ({@link #toJson(FhirVersion)}): R4 and R5 TestScripts are alike in
 * everything this builder can say, apart from {@code assert.stopTestOnFail}, which R5 requires. {@link Lab#run} writes
 * it as the version of its server, so one experiment runs on both.
 *
 * <pre>{@code
 * LabScript.named("patient-name")
 *     .fixture("patient", "Patient/HL7ATCorePatientExample01")   // created on the server first, deleted afterwards
 *     .read("patient")                                           // GET Patient/<id the server gave it>
 *     .status(200)
 *     .expression("Patient.name.family", "Bucher")               // FHIRPath, equals
 *     .path("$.name[0].family", "Bucher");                       // JSONPath (XPath on an XML response)
 * }</pre>
 *
 * <p>Every operation keeps its response as {@code r1}, {@code r2}, … ({@link #as} renames the last one). An assertion
 * looks at the last response, or at {@link #on the one named}; variables and {@code *SameAs} read others.
 */
public final class LabScript {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String OPERATION_CODES = "http://terminology.hl7.org/CodeSystem/testscript-operation-codes";

    /** The operators of an assertion ({@code TestScript.setup.action.assert.operator}). */
    public enum Op {
        EQUALS("equals"), NOT_EQUALS("notEquals"), IN("in"), NOT_IN("notIn"), GREATER_THAN("greaterThan"),
        LESS_THAN("lessThan"), EMPTY("empty"), NOT_EMPTY("notEmpty"), CONTAINS("contains"),
        NOT_CONTAINS("notContains");

        private final String code;

        Op(String code) {
            this.code = code;
        }
    }

    private final String name;
    private final ArrayNode fixtures = JSON.createArrayNode();
    private final ArrayNode contained = JSON.createArrayNode();
    private final ArrayNode variables = JSON.createArrayNode();
    private final ArrayNode actions = JSON.createArrayNode();
    private final Map<String, String> fixtureTypes = new HashMap<>();
    private int responses;
    private ObjectNode lastOperation;
    private String source;

    private LabScript(String name) {
        this.name = name;
    }

    /** A TestScript called {@code name} (letters, digits and dashes; also the name of its result folder). */
    public static LabScript named(String name) {
        return new LabScript(name);
    }

    public String name() {
        return name;
    }

    // ---- fixtures ------------------------------------------------------------------------------------------

    /**
     * A fixture from the Example Instances of AT Core ({@code testdata/r4/Example_Instances} or the R5 folder, whichever
     * the script runs on), created on the
     * server before the first action and deleted after the last; references between fixtures are rewritten to the ids
     * the server gives.
     *
     * @param resource {@code <Type>/<id>}, e.g. {@code Patient/HL7ATCorePatientExample01} for the file
     *                 {@code Patient-HL7ATCorePatientExample01.json}
     */
    public LabScript fixture(String id, String resource) {
        return addFixture(id, resource, true);
    }

    /** A fixture that only serves as the body of a request ({@link #create}, {@link #validate}); not created. */
    public LabScript body(String id, String resource) {
        return addFixture(id, resource, false);
    }

    private LabScript addFixture(String id, String resource, boolean created) {
        fixtureTypes.put(id, resource.substring(0, resource.indexOf('/')));
        fixtures.addObject().put("id", id).put("autocreate", created).put("autodelete", created)
                .putObject("resource").put("reference", resource);
        return this;
    }

    /**
     * Like {@link #fixture}, with the resource written right here: created on the server first and deleted afterwards.
     * It becomes a {@code contained} resource of the TestScript.
     *
     * @param json the resource as JSON; its {@code id} is set to {@code id}
     */
    public LabScript inlineFixture(String id, String json) {
        return addInline(id, json, true);
    }

    /** Like {@link #body}, with the resource written right here. */
    public LabScript inlineBody(String id, String json) {
        return addInline(id, json, false);
    }

    private LabScript addInline(String id, String json, boolean created) {
        try {
            ObjectNode resource = (ObjectNode) JSON.readTree(json);
            resource.put("id", id);
            contained.add(resource);
            fixtureTypes.put(id, resource.get("resourceType").asText());
        } catch (IOException e) {
            throw new UncheckedIOException("The resource '" + id + "' is no JSON: " + e.getMessage(), e);
        }
        fixtures.addObject().put("id", id).put("autocreate", created).put("autodelete", created)
                .putObject("resource").put("reference", "#" + id);
        return this;
    }

    // ---- operations ----------------------------------------------------------------------------------------

    /** {@code GET [base]/<Type>/<id>} of a fixture the server has created. */
    public LabScript read(String fixture) {
        return operation("read", fixtureTypes.get(fixture)).with("targetId", fixture);
    }

    /** {@code GET [base]/<type>/<id>} of a resource that is on the server under that id. */
    public LabScript read(String type, String id) {
        return operation("read", type).with("params", "/" + id);
    }

    /** {@code GET [base]/<type><params>}, e.g. {@code search("Patient", "?family=Bucher&_summary=count")}. */
    public LabScript search(String type, String params) {
        return operation("search", type).with("params", params);
    }

    /** {@code POST [base]/<Type>} with the body of a fixture. */
    public LabScript create(String fixture) {
        return operation("create", fixtureTypes.get(fixture)).with("sourceId", fixture);
    }

    /** {@code POST [base]/<Type>/$validate} with the body of a fixture: the server's verdict as OperationOutcome. */
    public LabScript validate(String fixture) {
        return operation("operation", fixtureTypes.get(fixture)).with("params", "/$validate")
                .with("sourceId", fixture);
    }

    /** {@code DELETE [base]/<type>/<id>}; {@code id} may be a {@code ${variable}}. */
    public LabScript delete(String type, String id) {
        return operation("delete", type).with("params", "/" + id);
    }

    /** {@code GET <url>} as it is, e.g. the {@code next} link of a Bundle: {@code fetch("${next}")}. */
    public LabScript fetch(String url) {
        operation("read", null).with("url", url);
        lastOperation.put("encodeRequestUrl", false);
        return this;
    }

    /** {@code GET [base]/metadata}. */
    public LabScript capabilities() {
        return operation("capabilities", null);
    }

    /** Asks for XML instead of JSON in the last operation ({@code Accept: application/fhir+xml}). */
    public LabScript xml() {
        return with("accept", "xml");
    }

    /** Names the response of the last operation (instead of {@code rN}). */
    public LabScript as(String responseId) {
        return with("responseId", responseId);
    }

    /** The id the response of the last operation is kept under. */
    public String lastResponse() {
        return lastOperation.get("responseId").asText();
    }

    private LabScript operation(String code, String resource) {
        lastOperation = actions.addObject().putObject("operation");
        lastOperation.putObject("type").put("system", OPERATION_CODES).put("code", code);
        if (resource != null) {
            lastOperation.put("resource", resource);
        }
        lastOperation.put("encodeRequestUrl", true).put("responseId", "r" + ++responses);
        source = null;
        return this;
    }

    private LabScript with(String field, String value) {
        lastOperation.put(field, value);
        return this;
    }

    // ---- assertions ----------------------------------------------------------------------------------------

    /** Later assertions look at this response instead of the last one; ends with the next operation. */
    public LabScript on(String responseId) {
        source = responseId;
        return this;
    }

    /** The HTTP status is this code. */
    public LabScript status(int code) {
        return statusIn(String.valueOf(code));
    }

    /** The HTTP status is one of these codes, e.g. {@code "200,201"}. */
    public LabScript statusIn(String codes) {
        // like the PoC's TestScripts: the codes are the expected value, "in" for several
        return assertion("HTTP status " + (codes.contains(",") ? "in " : "") + codes,
                codes.contains(",") ? Op.IN : Op.EQUALS).put("responseCode", codes).finish();
    }

    /** The response header {@code name} equals {@code value}. */
    public LabScript header(String name, String value) {
        return header(name, Op.EQUALS, value);
    }

    public LabScript header(String name, Op operator, String value) {
        return assertion("header " + name + " " + operator.code + " " + value, operator)
                .put("headerField", name).put("value", value).finish();
    }

    /** The response header {@code name} is {@link Op#EMPTY} (not sent) or {@link Op#NOT_EMPTY}. */
    public LabScript header(String name, Op operator) {
        return assertion("header " + name + " " + operator.code, operator).put("headerField", name).finish();
    }

    /** The FHIRPath {@code expression} on the response equals {@code value}. */
    public LabScript expression(String expression, String value) {
        return expression(expression, Op.EQUALS, value);
    }

    public LabScript expression(String expression, Op operator, String value) {
        return assertion("FHIRPath " + expression + " " + operator.code + " " + value, operator)
                .put("expression", expression).put("value", value).finish();
    }

    /** The FHIRPath {@code expression} is {@link Op#EMPTY} or {@link Op#NOT_EMPTY}. */
    public LabScript expression(String expression, Op operator) {
        return assertion("FHIRPath " + expression + " " + operator.code, operator)
                .put("expression", expression).finish();
    }

    /** The FHIRPath {@code expression} equals what {@code otherExpression} gives on the response {@code other}. */
    public LabScript expressionSameAs(String expression, String other, String otherExpression) {
        return assertion("FHIRPath " + expression + " equals " + otherExpression + " of " + other, Op.EQUALS)
                .put("expression", expression).put("compareToSourceId", other)
                .put("compareToSourceExpression", otherExpression).finish();
    }

    /** The JSONPath (JSON response) or XPath (XML response) {@code path} equals {@code value}. */
    public LabScript path(String path, String value) {
        return path(path, Op.EQUALS, value);
    }

    public LabScript path(String path, Op operator, String value) {
        return assertion("path " + path + " " + operator.code + " " + value, operator)
                .put("path", path).put("value", value).finish();
    }

    /** The path is {@link Op#EMPTY} or {@link Op#NOT_EMPTY}. */
    public LabScript path(String path, Op operator) {
        return assertion("path " + path + " " + operator.code, operator).put("path", path).finish();
    }

    /** The path equals what {@code otherPath} gives on the response {@code other}. */
    public LabScript pathSameAs(String path, String other, String otherPath) {
        return assertion("path " + path + " equals " + otherPath + " of " + other, Op.EQUALS)
                .put("path", path).put("compareToSourceId", other).put("compareToSourcePath", otherPath).finish();
    }

    /** The {@code Content-Type} of the response is {@code json} or {@code xml} (or a media type). */
    public LabScript contentType(String type) {
        return assertion("Content-Type " + type, Op.EQUALS).put("contentType", type).finish();
    }

    /** An assertion being built: the fields of the check are added with {@code put}, {@link #finish} adds it. */
    private Assertion assertion(String description, Op operator) {
        ObjectNode node = actions.addObject().putObject("assert");
        node.put("description", description).put("direction", "response").put("operator", operator.code);
        node.put("warningOnly", false);
        return new Assertion(node);
    }

    private final class Assertion {
        private final ObjectNode node;

        private Assertion(ObjectNode node) {
            this.node = node;
        }

        Assertion put(String field, String value) {
            node.put(field, value);
            return this;
        }

        LabScript finish() {
            if (source != null) {
                node.put("sourceId", source);
            }
            return LabScript.this;
        }
    }

    // ---- variables -----------------------------------------------------------------------------------------

    /** {@code ${name}} in later URLs and values: what the FHIRPath {@code expression} gives on the response. */
    public LabScript variableFromExpression(String name, String expression, String responseId) {
        variables.addObject().put("name", name).put("expression", expression).put("sourceId", responseId);
        return this;
    }

    /** {@code ${name}}: what the JSONPath or XPath {@code path} gives on the response. */
    public LabScript variableFromPath(String name, String path, String responseId) {
        variables.addObject().put("name", name).put("path", path).put("sourceId", responseId);
        return this;
    }

    /** {@code ${name}}: the value of a response header, e.g. {@code Location}. */
    public LabScript variableFromHeader(String name, String header, String responseId) {
        variables.addObject().put("name", name).put("headerField", header).put("sourceId", responseId);
        return this;
    }

    // ---- result --------------------------------------------------------------------------------------------

    /** The TestScript as R4 JSON. */
    public String toJson() {
        return toJson(FhirVersion.R4);
    }

    /**
     * The TestScript as JSON of the version.
     *
     * @throws IllegalArgumentException for a version other than R4 and R5
     */
    public String toJson(FhirVersion version) {
        ObjectNode result = JSON.createObjectNode();
        result.put("resourceType", "TestScript").put("id", name)
                .put("url", "http://example.org/testrunner-lab/TestScript/" + name)
                .put("name", name).put("title", name).put("status", "draft");
        if (!contained.isEmpty()) {
            result.set("contained", contained);
        }
        if (!fixtures.isEmpty()) {
            result.set("fixture", fixtures);
        }
        if (!variables.isEmpty()) {
            result.set("variable", variables);
        }
        ObjectNode test = result.putArray("test").addObject();
        test.put("id", "test").put("name", name);
        test.set("action", actionsOf(version));
        return result.toPrettyString();
    }

    /** The actions as the version has them: R5 requires {@code assert.stopTestOnFail}, R4 has no such element. */
    private ArrayNode actionsOf(FhirVersion version) {
        return switch (version) {
            case R4 -> actions;
            case R5 -> {
                ArrayNode r5 = actions.deepCopy();
                r5.forEach(action -> {
                    if (action.has("assert")) {
                        ((ObjectNode) action.get("assert")).put("stopTestOnFail", false);
                    }
                });
                yield r5;
            }
            default -> throw new IllegalArgumentException("The lab writes TestScripts for R4 and R5, not for " + version);
        };
    }

    /**
     * Writes {@code Test_Scripts/TestScript-<name>-<version>.json} below {@code suiteDir}. The version in the name of the
     * file is the one the runner puts into its log lines (the key {@code testScript}), so the lines of an R4 and an R5
     * run of the same experiment can be told apart in {@code wire.log}.
     */
    Path writeTo(Path suiteDir, FhirVersion version) {
        Path file = suiteDir.resolve("Test_Scripts")
                .resolve("TestScript-" + name + "-" + version.name().toLowerCase(Locale.ROOT) + ".json");
        try {
            Files.createDirectories(file.getParent());
            Files.writeString(file, toJson(version));
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot write " + file, e);
        }
        return file;
    }

    @Override
    public String toString() {
        return toJson();
    }
}
