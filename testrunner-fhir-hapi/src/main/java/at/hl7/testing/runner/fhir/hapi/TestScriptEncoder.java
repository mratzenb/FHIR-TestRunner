package at.hl7.testing.runner.fhir.hapi;

import at.hl7.testing.runner.core.model.Action;
import at.hl7.testing.runner.core.model.Assertion;
import at.hl7.testing.runner.core.model.Body;
import at.hl7.testing.runner.core.model.CapabilityRequirement;
import at.hl7.testing.runner.core.model.Check;
import at.hl7.testing.runner.core.model.Destination;
import at.hl7.testing.runner.core.model.FhirVersion;
import at.hl7.testing.runner.core.model.FixtureDefinition;
import at.hl7.testing.runner.core.model.Operation;
import at.hl7.testing.runner.core.model.ProfileDeclaration;
import at.hl7.testing.runner.core.model.RequestHeader;
import at.hl7.testing.runner.core.model.TestDefinition;
import at.hl7.testing.runner.core.model.TestScript;
import at.hl7.testing.runner.core.model.VariableDefinition;
import at.hl7.testing.runner.core.spi.AuthoringInfo;
import at.hl7.testing.runner.core.spi.TestScriptFormatException;
import ca.uhn.fhir.context.FhirContext;
import ca.uhn.fhir.parser.DataFormatException;
import ca.uhn.fhir.util.FhirTerser;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.hl7.fhir.instance.model.api.IBase;
import org.hl7.fhir.instance.model.api.IBaseElement;
import org.hl7.fhir.instance.model.api.IBaseResource;
import org.hl7.fhir.instance.model.api.IPrimitiveType;

import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Builds the {@code TestScript} resource of any FHIR version from the version-neutral model and an
 * {@link AuthoringInfo}, by element name like {@link TestScriptMapper} reads one and {@link TestReportEncoder} writes a
 * report, so it exists once for all versions. It is the inverse of the mapper: for what the mapper reads, reading what
 * is written gives the model back.
 *
 * <p>The differences between versions are the ones the mapper already absorbs – {@code profile} is a {@code Reference}
 * (R4) or a {@code canonical} (R5), {@code resource} a {@code code} or a {@code uri} – and the ones of the
 * {@link TestScriptDialect}. What a version cannot express is a {@link TestScriptFormatException} naming the element,
 * never a silent drop: a code its enumeration lacks, {@code stopTestOnFail} in R4, a fixture that needs a contained
 * resource the model does not hold, an assertion in the teardown.
 *
 * <p>Elements the specification requires and the runner ignores are written with their natural value
 * ({@code encodeRequestUrl}, {@code warningOnly}, {@code capability.required} and {@code validated}); the ones the
 * model cannot know – the destination's and origin's profiles, contained resources – are not invented.
 */
final class TestScriptEncoder {

    /** The system of {@code operation.type}, in R4 and in R5. */
    static final String OPERATION_CODES = "http://terminology.hl7.org/CodeSystem/testscript-operation-codes";
    /** The system of {@code destination.profile}, in R4 and in R5. */
    static final String DESTINATION_TYPES = "http://terminology.hl7.org/CodeSystem/testscript-profile-destination-types";

    private static final ObjectMapper JSON = new ObjectMapper();

    private final FhirVersion version;
    private final FhirContext context;
    private final TestScriptDialect dialect;

    TestScriptEncoder(FhirVersion version, FhirContext context, TestScriptDialect dialect) {
        this.version = version;
        this.context = context;
        this.dialect = dialect;
    }

    Body encode(TestScript testScript, AuthoringInfo info) {
        FhirTerser terser = context.newTerser();
        IBaseResource resource = context.getResourceDefinition("TestScript").newInstance();
        if (testScript.id() != null) {
            resource.setId(testScript.id());
        }
        String url = testScript.url() != null ? testScript.url() : info.url();
        if (url == null && dialect.requiresUrl()) {
            throw new TestScriptFormatException("TestScript.url is required in FHIR " + version + ", but the TestScript"
                    + " has none and the AuthoringInfo gives no default");
        }
        String name = testScript.name() != null ? testScript.name() : info.name();
        if (name == null) {
            throw new TestScriptFormatException("TestScript.name is required in FHIR " + version + ", but the TestScript"
                    + " has none and the AuthoringInfo gives no default");
        }
        set(terser, resource, "TestScript", "url", url);
        set(terser, resource, "TestScript", "name", name);
        set(terser, resource, "TestScript", "title", testScript.title());
        set(terser, resource, "TestScript", "status", info.status());
        set(terser, resource, "TestScript", "date", info.date() == null ? null
                : DateTimeFormatter.ISO_INSTANT.format(info.date()));
        set(terser, resource, "TestScript", "publisher", info.publisher());
        set(terser, resource, "TestScript", "description", info.description());

        for (Destination destination : testScript.destinations()) {
            IBase element = terser.addElement(resource, "destination");
            set(terser, element, "TestScript.destination", "index", String.valueOf(destination.index()));
            if (destination.profile() != null) {
                set(terser, element, "TestScript.destination", "profile.system", DESTINATION_TYPES);
                set(terser, element, "TestScript.destination", "profile.code", destination.profile());
            }
        }
        if (!testScript.capabilities().isEmpty()) {
            IBase metadata = terser.addElement(resource, "metadata");
            for (CapabilityRequirement capability : testScript.capabilities()) {
                capability(terser, terser.addElement(metadata, "capability"), capability);
            }
        }
        for (FixtureDefinition fixture : testScript.fixtures()) {
            fixture(terser, terser.addElement(resource, "fixture"), fixture);
        }
        List<String> canonicalIds = new ArrayList<>();
        for (ProfileDeclaration profile : testScript.profiles()) {
            IBase element = terser.addElement(resource, "profile");
            profile(terser, element, profile);
            if (element instanceof IPrimitiveType<?>) {
                canonicalIds.add(profile.id());
            }
        }
        for (VariableDefinition variable : testScript.variables()) {
            variable(terser, terser.addElement(resource, "variable"), variable);
        }
        if (!testScript.setup().isEmpty()) {
            actions(terser, terser.addElement(resource, "setup"), "TestScript.setup", testScript.setup(), true);
        }
        for (TestDefinition test : testScript.tests()) {
            IBase element = terser.addElement(resource, "test");
            String path = "TestScript.test '" + test.name() + "'";
            set(terser, element, path, "name", test.name());
            set(terser, element, path, "description", test.description());
            actions(terser, element, path, test.actions(), true);
        }
        if (!testScript.teardown().isEmpty()) {
            actions(terser, terser.addElement(resource, "teardown"), "TestScript.teardown", testScript.teardown(), false);
        }
        String json = context.newJsonParser().setPrettyPrint(true).encodeResourceToString(resource);
        return Body.json(canonicalIds.isEmpty() ? json : withElementIds(json, "profile", canonicalIds));
    }

    /**
     * HAPI writes the id of a primitive element, the id {@code TestScript.profile} has in R5 and that
     * {@code validateProfileId} refers to, only if the primitive also has an extension. The JSON is completed with
     * {@code _<name>: [{"id": …}, …]} after {@code <name>}, as FHIR writes it and HAPI reads it.
     */
    private static String withElementIds(String json, String name, List<String> ids) {
        try {
            ObjectNode resource = (ObjectNode) JSON.readTree(json);
            ArrayNode elements = JSON.createArrayNode();
            ids.forEach(id -> elements.addObject().put("id", id));
            ObjectNode completed = JSON.createObjectNode();
            resource.properties().forEach(field -> {
                completed.set(field.getKey(), field.getValue());
                if (field.getKey().equals(name)) {
                    completed.set("_" + name, elements);
                }
            });
            return JSON.writerWithDefaultPrettyPrinter().writeValueAsString(completed);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("The JSON HAPI wrote cannot be read", e);
        }
    }

    private void capability(FhirTerser terser, IBase element, CapabilityRequirement capability) {
        String path = "TestScript.metadata.capability";
        set(terser, element, path, "required", String.valueOf(capability.required()));
        set(terser, element, path, "validated", String.valueOf(capability.validated()));
        set(terser, element, path, "description", capability.description());
        set(terser, element, path, "destination", capability.destination() == null ? null
                : String.valueOf(capability.destination()));
        for (String link : capability.links()) {
            addValue(terser, element, path, "link", link);
        }
        set(terser, element, path, "capabilities", capability.capabilities());
    }

    private void fixture(FhirTerser terser, IBase element, FixtureDefinition fixture) {
        String path = "TestScript.fixture '" + fixture.id() + "'";
        ((IBaseElement) element).setId(fixture.id());
        set(terser, element, path, "autocreate", String.valueOf(fixture.autocreate()));
        set(terser, element, path, "autodelete", String.valueOf(fixture.autodelete()));
        if (fixture.reference() != null && fixture.reference().startsWith("#")) {
            throw new TestScriptFormatException(path + ".resource.reference '" + fixture.reference() + "' names a"
                    + " contained resource, which the model does not hold and so cannot be written; use an Example"
                    + " Instance");
        }
        set(terser, element, path, "resource.reference", fixture.reference());
    }

    /** A {@code Reference} (R4) or a {@code canonical} (R5), with the id on the element either way. */
    private void profile(FhirTerser terser, IBase element, ProfileDeclaration profile) {
        if (element instanceof IPrimitiveType<?> canonical) {
            canonical.setValueAsString(profile.canonical());
        } else {
            set(terser, element, "TestScript.profile '" + profile.id() + "'", "reference", profile.canonical());
        }
        ((IBaseElement) element).setId(profile.id());
    }

    private void variable(FhirTerser terser, IBase element, VariableDefinition variable) {
        String path = "TestScript.variable '" + variable.name() + "'";
        set(terser, element, path, "name", variable.name());
        set(terser, element, path, "defaultValue", variable.defaultValue());
        set(terser, element, path, "expression", variable.expression());
        set(terser, element, path, "headerField", variable.headerField());
        set(terser, element, path, "hint", variable.hint());
        set(terser, element, path, "path", variable.path());
        set(terser, element, path, "sourceId", variable.sourceId());
    }

    /**
     * Adds the actions to a setup, test or teardown.
     *
     * @param asserts whether the parent can hold assertions; a teardown has operations only
     */
    private void actions(FhirTerser terser, IBase parent, String path, List<Action> actions, boolean asserts) {
        int number = 0;
        for (Action action : actions) {
            number++;
            String where = path + ", action " + number;
            IBase element = terser.addElement(parent, "action");
            switch (action) {
                case Operation operation -> operation(terser, terser.addElement(element, "operation"),
                        where + " operation", operation);
                case Assertion assertion -> {
                    if (!asserts) {
                        throw new TestScriptFormatException(where + ": a teardown holds operations only, not an assert");
                    }
                    assertion(terser, terser.addElement(element, "assert"), where + " assert", assertion);
                }
            }
        }
    }

    private void operation(FhirTerser terser, IBase element, String path, Operation operation) {
        String typeCode = operation.typeCode();
        if (typeCode != null) {
            set(terser, element, path, "type.system", OPERATION_CODES);
            set(terser, element, path, "type.code", typeCode);
        }
        set(terser, element, path, "resource", operation.resource());
        set(terser, element, path, "label", operation.label());
        set(terser, element, path, "description", operation.description());
        set(terser, element, path, "accept", operation.accept());
        set(terser, element, path, "contentType", operation.contentType());
        set(terser, element, path, "destination", operation.destination() == null ? null
                : String.valueOf(operation.destination()));
        set(terser, element, path, "encodeRequestUrl", String.valueOf(operation.encodeRequestUrl()));
        set(terser, element, path, "method", operation.method() == null ? null
                : operation.method().name().toLowerCase(Locale.ROOT));
        set(terser, element, path, "params", operation.params());
        for (RequestHeader header : operation.requestHeaders()) {
            IBase requestHeader = terser.addElement(element, "requestHeader");
            set(terser, requestHeader, path + " requestHeader", "field", header.field());
            set(terser, requestHeader, path + " requestHeader", "value", header.value());
        }
        set(terser, element, path, "requestId", operation.requestId());
        set(terser, element, path, "responseId", operation.responseId());
        set(terser, element, path, "sourceId", operation.sourceId());
        set(terser, element, path, "targetId", operation.targetId());
        set(terser, element, path, "url", operation.url());
    }

    private void assertion(FhirTerser terser, IBase element, String path, Assertion assertion) {
        set(terser, element, path, "label", assertion.label());
        set(terser, element, path, "description", assertion.description());
        set(terser, element, path, "direction", assertion.direction());
        set(terser, element, path, "compareToSourceId", assertion.compareToSourceId());
        set(terser, element, path, "compareToSourceExpression", assertion.compareToSourceExpression());
        set(terser, element, path, "compareToSourcePath", assertion.compareToSourcePath());
        switch (assertion.check()) {
            case Check.ContentType c -> set(terser, element, path, "contentType", c.expected());
            case Check.Expression c -> set(terser, element, path, "expression", c.expression());
            case Check.HeaderField c -> set(terser, element, path, "headerField", c.name());
            case Check.MinimumId c -> set(terser, element, path, "minimumId", c.fixtureId());
            case Check.NavigationLinks c -> set(terser, element, path, "navigationLinks", String.valueOf(c.expected()));
            case Check.Path c -> set(terser, element, path, "path", c.path());
            case Check.RequestMethod c -> set(terser, element, path, "requestMethod", c.method());
            case Check.RequestUrl c -> set(terser, element, path, "requestURL", c.url());
            case Check.Resource c -> set(terser, element, path, "resource", c.type());
            case Check.Response c -> set(terser, element, path, "response", c.code());
            case Check.ResponseCode c -> set(terser, element, path, "responseCode", c.codes());
            case Check.ValidateProfile c -> set(terser, element, path, "validateProfileId", c.profileId());
        }
        set(terser, element, path, "operator", assertion.operator() == null ? null : assertion.operator().code());
        set(terser, element, path, "sourceId", assertion.sourceId());
        set(terser, element, path, "value", assertion.value());
        set(terser, element, path, "warningOnly", String.valueOf(assertion.warningOnly()));
        if (dialect.hasStopTestOnFail()) {
            set(terser, element, path, "stopTestOnFail", String.valueOf(assertion.stopTestOnFail()));
        } else if (assertion.stopTestOnFail()) {
            throw new TestScriptFormatException(path + ": assert.stopTestOnFail does not exist in FHIR " + version
                    + ", so an assertion that stops the test cannot be written");
        }
    }

    /** Sets a primitive child; a {@code null} value leaves the element out. */
    private void set(FhirTerser terser, IBase parent, String path, String element, String value) {
        if (value == null) {
            return;
        }
        try {
            terser.setElement(parent, element, value);
        } catch (DataFormatException | IllegalArgumentException e) {
            throw unsupported(path, element, value, e);
        }
    }

    /** Adds one value to a repeating primitive child. */
    private void addValue(FhirTerser terser, IBase parent, String path, String element, String value) {
        try {
            terser.addElement(parent, element, value);
        } catch (DataFormatException | IllegalArgumentException e) {
            throw unsupported(path, element, value, e);
        }
    }

    private TestScriptFormatException unsupported(String path, String element, String value, RuntimeException cause) {
        return new TestScriptFormatException(path + "." + element + " '" + value + "' cannot be written in FHIR "
                + version + ": " + cause.getMessage(), cause);
    }
}
