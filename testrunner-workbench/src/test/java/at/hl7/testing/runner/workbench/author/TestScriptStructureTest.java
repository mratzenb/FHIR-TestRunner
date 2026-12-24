package at.hl7.testing.runner.workbench.author;

import at.hl7.testing.runner.core.engine.ActionVocabulary;
import at.hl7.testing.runner.core.engine.TestScriptInspector;
import at.hl7.testing.runner.core.model.Assertion;
import at.hl7.testing.runner.core.model.Body;
import at.hl7.testing.runner.core.model.Check;
import at.hl7.testing.runner.core.model.FhirVersion;
import at.hl7.testing.runner.core.model.Operation;
import at.hl7.testing.runner.core.model.OperationType;
import at.hl7.testing.runner.core.model.Operator;
import at.hl7.testing.runner.core.model.TestScript;
import at.hl7.testing.runner.core.spi.FhirVersionRegistry;
import at.hl7.testing.runner.workbench.Samples;
import at.hl7.testing.runner.workbench.WorkbenchFixture;
import at.hl7.testing.runner.workbench.common.WorkbenchException;
import at.hl7.testing.runner.workbench.workspace.Suite;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The structured editor (ADR-0034, ADR-0028 P4): a TestScript described by its parts, and edits by the path of an element that change
 * the text and nothing else. What the editor offers is held against the runner: every element it writes is one the version modules read
 * without ignoring it, every check and type of operation it offers reads as the runner's, and what it writes passes the check of a run.
 */
class TestScriptStructureTest {

    static final ObjectMapper JSON = new ObjectMapper();
    static final String PUBLISHER = "kept although the runner ignores it";

    @TempDir
    Path workspace;
    @TempDir
    Path cache;
    WorkbenchFixture fixture;
    TestScriptStructure structure;
    final FhirVersionRegistry versions = FhirVersionRegistry.fromServiceLoader();

    @BeforeEach
    void start() {
        fixture = new WorkbenchFixture(workspace, cache);
        structure = fixture.workbench.testScriptStructure();
        fixture.workbench.suites().create(new Suite("r4", "r4", "R4", List.of(), null, null));
        fixture.workbench.suites().create(new Suite("r5", "r5", "R5", List.of(), null, null));
        fixture.workbench.suites().create(new Suite("auto", "auto", "AUTO", List.of(), null, null));
        Path examples = fixture.workbench.workspace().root().resolve("r4").resolve("Example_Instances");
        Samples.write(examples, "Patient-pat-1.json", Samples.PATIENT);
        Samples.write(examples, "Organization-org-1.json", Samples.ORGANIZATION);
    }

    @AfterEach
    void stop() {
        fixture.close();
    }

    /** A TestScript with a fixture, a test of two actions, a teardown and an element the editor does not edit. */
    String script() {
        return Samples.testScript("sample", "Patient/pat-1", null).replace("\"status\":\"draft\",", "\"status\":\"draft\","
                + "\"publisher\":\"" + PUBLISHER + "\",\"extension\":[{\"url\":\"http://example.org/x\",\"valueString\":\"y\"}],")
                .replace("\"responseId\":\"created\"}}", "\"responseId\":\"created\",\"requestHeader\":[{\"field\":\"X-A\","
                        + "\"value\":\"b\"}]}}")
                .replace("\"test\":[", "\"teardown\":{\"action\":[{\"operation\":{\"type\":{\"system\":\""
                        + TestScriptStructure.OPERATION_CODES + "\",\"code\":\"delete\"},\"resource\":\"Patient\","
                        + "\"targetId\":\"created\"}}]},\"test\":[");
    }

    Structure describe(String suite, String text, StructureEdit... edits) {
        return structure.describe(suite, new StructureRequest(text, List.of(edits)));
    }

    static JsonNode tree(String text) {
        try {
            return JSON.readTree(text);
        } catch (IOException e) {
            throw new AssertionError("not JSON: " + text, e);
        }
    }

    // ---- the description

    @Test
    void aTestScriptIsDescribedByItsPartsWithTheElementsEachActionHasAndTheOnesTheFormDoesNotEdit() {
        Structure described = describe("r4", script());

        assertThat(described.editable()).isTrue();
        assertThat(described.version()).isEqualTo("R4");
        assertThat(described.sections()).extracting(StructurePart::path).containsExactly("setup", "test[0]", "teardown");
        assertThat(described.sections().get(1).name()).isEqualTo("create");
        assertThat(described.sections().get(0).allowsAssertions()).isTrue();
        assertThat(described.sections().get(2).allowsAssertions()).as("the teardown holds operations only").isFalse();
        assertThat(described.sections().get(0).actions()).isEmpty();

        StructureAction operation = described.sections().get(1).actions().get(0);
        assertThat(operation.path()).isEqualTo("test[0].action[0]");
        assertThat(operation.kind()).isEqualTo("operation");
        assertThat(operation.summary()).isEqualTo("create Patient with patient");
        assertThat(operation.fields()).extracting(StructureField::name, StructureField::value).containsExactly(
                org.assertj.core.groups.Tuple.tuple("type", "create"), org.assertj.core.groups.Tuple.tuple("resource", "Patient"),
                org.assertj.core.groups.Tuple.tuple("responseId", "created"),
                org.assertj.core.groups.Tuple.tuple("sourceId", "patient"));
        assertThat(operation.others()).as("what the form does not edit stays, and is said").containsExactly("requestHeader");

        StructureAction assertion = described.sections().get(1).actions().get(1);
        assertThat(assertion.kind()).isEqualTo("assert");
        assertThat(assertion.fields()).extracting(StructureField::name, StructureField::value).containsExactly(
                org.assertj.core.groups.Tuple.tuple("responseCode", "201"), org.assertj.core.groups.Tuple.tuple("direction", "response"),
                org.assertj.core.groups.Tuple.tuple("warningOnly", "false"));
        assertThat(assertion.summary()).isEqualTo("The status code is 201");
        assertThat(described.sections().get(2).actions().get(0).summary()).isEqualTo("delete Patient of created");
    }

    @Test
    void theIdsAnActionCanReferToAreTheFixturesAndTheResponsesAndRequestsThatAreKept() {
        Structure described = describe("r4", script());

        assertThat(described.ids()).containsExactly("patient", "created");
        assertThat(described.profileIds()).isEmpty();
        assertThat(describe("r4", Samples.testScript("p", "Patient/pat-1", "http://example.org/fhir/StructureDefinition/x")
                .replace("\"profile\":[{\"id\":\"example-profile\"", "\"profile\":[{\"id\":\"example-profile\"")).profileIds())
                .containsExactly("example-profile");
    }

    @Test
    void theVersionIsTheSuitesPinElseTheOneTheTestScriptReadsAsElseR4() {
        assertThat(describe("r5", script()).version()).isEqualTo("R5");
        assertThat(describe("auto", script()).version()).isIn("R4", "R5");
        assertThat(describe("auto", "{\"resourceType\":\"TestScript\"}").version()).isIn("R4", "R5");
    }

    @Test
    void aTestScriptInXmlOrTextThatIsNoTestScriptIsNotEditableWithTheReasonAndAnEditOfItIsRefused() {
        Structure xml = describe("r4", "<TestScript xmlns=\"http://hl7.org/fhir\"><id value=\"x\"/></TestScript>");
        Structure garbage = describe("r4", "{ not json");
        Structure patient = describe("r4", "{\"resourceType\":\"Patient\"}");

        assertThat(xml.editable()).isFalse();
        assertThat(xml.format()).isEqualTo("xml");
        assertThat(xml.reason()).contains("edited as text");
        assertThat(garbage.editable()).isFalse();
        assertThat(garbage.reason()).contains("not JSON");
        assertThat(patient.editable()).isFalse();
        assertThat(patient.reason()).contains("not a TestScript");
        assertThat(xml.sections()).isEmpty();
        assertThat(xml.text()).as("the text comes back as it was").startsWith("<TestScript");
        assertThatThrownBy(() -> describe("r4", "{ not json", StructureEdit.addTest("t"))).isInstanceOf(WorkbenchException.class)
                .hasMessageContaining("change the text");
    }

    @Test
    void aTestScriptWithNoSetupTestsOrTeardownIsDescribedAsEmptyParts() {
        Structure described = describe("r4", "{\"resourceType\":\"TestScript\",\"id\":\"e\"}");

        assertThat(described.editable()).isTrue();
        assertThat(described.sections()).extracting(StructurePart::kind).containsExactly("setup", "teardown");
    }

    // ---- editing by the path of an element

    @Test
    void anElementIsSetByTheTypeItIsWrittenAsAndTheRestOfTheFileIsKept() {
        Structure edited = describe("r4", script(), StructureEdit.set("test[0].action[1]", "responseCode", "200"),
                StructureEdit.set("test[0].action[1]", "warningOnly", "true"),
                StructureEdit.set("test[0].action[0]", "destination", "2"),
                StructureEdit.set("test[0].action[0]", "type", "update"),
                StructureEdit.set("test[0]", "name", "create-it"));

        JsonNode root = tree(edited.text());
        JsonNode test = root.path("test").get(0);
        assertThat(test.path("name").asText()).isEqualTo("create-it");
        assertThat(test.path("action").get(1).path("assert").path("responseCode").asText()).isEqualTo("200");
        assertThat(test.path("action").get(1).path("assert").path("warningOnly").isBoolean()).as("a boolean is a boolean").isTrue();
        assertThat(test.path("action").get(0).path("operation").path("destination").isInt()).as("an integer is a number").isTrue();
        assertThat(test.path("action").get(0).path("operation").path("type").path("code").asText()).isEqualTo("update");
        assertThat(test.path("action").get(0).path("operation").path("type").path("system").asText())
                .as("the system of the code is kept").isEqualTo(TestScriptStructure.OPERATION_CODES);
        assertThat(root.path("publisher").asText()).as("what the runner ignores stays").isEqualTo(PUBLISHER);
        assertThat(root.path("extension").get(0).path("valueString").asText()).isEqualTo("y");
        assertThat(test.path("action").get(0).path("operation").path("requestHeader").get(0).path("field").asText())
                .isEqualTo("X-A");
        assertThat(edited.sections().get(1).actions().get(0).fields()).extracting(StructureField::name)
                .containsExactly("type", "resource", "destination", "responseId", "sourceId");
    }

    @Test
    void theOrderOfTheElementsIsKeptAndTheTextIsTwoSpacesOfIndentEndingInANewline() {
        Structure edited = describe("r4", script(), StructureEdit.set("test[0].action[1]", "responseCode", "200"));

        List<String> keys = new ArrayList<>();
        tree(edited.text()).fieldNames().forEachRemaining(keys::add);
        List<String> before = new ArrayList<>();
        tree(script()).fieldNames().forEachRemaining(before::add);
        assertThat(keys).isEqualTo(before);
        assertThat(edited.text()).endsWith("}\n").contains("\n  \"resourceType\": \"TestScript\",");
    }

    @Test
    void anElementThatIsClearedOrSetToNothingIsRemoved() {
        Structure edited = describe("r4", script(), StructureEdit.clear("test[0].action[0]", "responseId"),
                StructureEdit.set("test[0].action[1]", "warningOnly", ""), StructureEdit.clear("test[0]", "name"));

        JsonNode test = tree(edited.text()).path("test").get(0);
        assertThat(test.has("name")).isFalse();
        assertThat(test.path("action").get(0).path("operation").has("responseId")).isFalse();
        assertThat(test.path("action").get(1).path("assert").has("warningOnly")).isFalse();
    }

    @Test
    void anAssertionHasExactlyOneCheckSoTheNewOneReplacesTheOld() {
        Structure edited = describe("r4", script(), StructureEdit.set("test[0].action[1]", "resource", "Patient"));

        JsonNode assertion = tree(edited.text()).path("test").get(0).path("action").get(1).path("assert");
        assertThat(assertion.has("responseCode")).isFalse();
        assertThat(assertion.path("resource").asText()).isEqualTo("Patient");
        assertThat(edited.sections().get(1).actions().get(1).fields().getFirst().name()).as("the check comes first")
                .isEqualTo("resource");
    }

    @Test
    void anActionIsAddedAtTheEndOrWhereAskedWithWhatARunNeedsAndWhatItStartsWith() {
        Structure edited = describe("r4", script(),
                StructureEdit.addAction("test[0]", "assert", Map.of("responseCode", "201", "operator", "equals")),
                new StructureEdit("add-action", "test[0]", null, null, "operation", 0, Map.of("type", "read", "resource", "Patient",
                        "targetId", "created")),
                StructureEdit.addAction("setup", "operation", Map.of("type", "capabilities")),
                StructureEdit.addAction("teardown", "operation", Map.of()));

        JsonNode root = tree(edited.text());
        JsonNode actions = root.path("test").get(0).path("action");
        assertThat(actions).hasSize(4);
        assertThat(actions.get(0).path("operation").path("type").path("code").asText()).isEqualTo("read");
        assertThat(actions.get(0).path("operation").path("encodeRequestUrl").asBoolean()).as("required by the specification").isTrue();
        assertThat(actions.get(3).path("assert").path("warningOnly").asBoolean(true)).isFalse();
        assertThat(actions.get(3).path("assert").path("responseCode").asText()).isEqualTo("201");
        assertThat(root.path("setup").path("action")).hasSize(1);
        assertThat(root.path("teardown").path("action")).hasSize(2);
    }

    @Test
    void theTeardownHoldsOperationsOnlySoAnAssertionIsRefusedThere() {
        assertThatThrownBy(() -> describe("r4", script(), StructureEdit.addAction("teardown", "assert", Map.of())))
                .isInstanceOf(WorkbenchException.class).hasMessageContaining("teardown holds operations only");
    }

    @Test
    void anActionIsRemovedAndMovedAndSoIsATest() {
        Structure edited = describe("r4", script(), StructureEdit.moveAction("test[0].action[1]", 0),
                StructureEdit.addTest("second"), StructureEdit.addAction("test[1]", "operation", Map.of("type", "search",
                        "resource", "Patient")), StructureEdit.moveTest("test[1]", 0), StructureEdit.removeAction("test[1].action[1]"),
                StructureEdit.removeTest("test[1]"));

        JsonNode tests = tree(edited.text()).path("test");
        assertThat(tests).hasSize(1);
        assertThat(tests.get(0).path("name").asText()).isEqualTo("second");
        assertThat(tests.get(0).path("action")).hasSize(1);
        assertThat(edited.sections()).extracting(StructurePart::path).containsExactly("setup", "test[0]", "teardown");
        assertThat(describe("r4", script(), StructureEdit.moveAction("test[0].action[1]", 0)).sections().get(1).actions().get(0)
                .kind()).isEqualTo("assert");
    }

    @Test
    void anEditThatCannotBeMadeRefusesAllAndSaysWhichAndWhy() {
        String text = script();
        Map<StructureEdit, String> refused = new LinkedHashMap<>();
        refused.put(StructureEdit.set("test[0].action[1]", "warningOnly", "maybe"), "true or false");
        refused.put(StructureEdit.set("test[0].action[0]", "destination", "two"), "whole number");
        refused.put(StructureEdit.set("test[0].action[0]", "bogus", "x"), "has no element 'bogus'");
        refused.put(StructureEdit.set("test[0].action[1]", "stopTestOnFail", "true"), "has no element 'stopTestOnFail'");
        refused.put(StructureEdit.set("test[0]", "action", "x"), "a test has");
        refused.put(StructureEdit.set("test[7].action[0]", "label", "x"), "there is no test[7]");
        refused.put(StructureEdit.set("test[0].action[9]", "label", "x"), "there is no test[0].action[9]");
        refused.put(StructureEdit.set("fixture[0]", "id", "x"), "is not an action");
        refused.put(StructureEdit.set("test[0].action[0].operation", "label", "x"), "is not an action");
        refused.put(StructureEdit.set("../test[0]", "name", "x"), "is not an action");
        refused.put(StructureEdit.addAction("test[0]", "bogus", Map.of()), "an operation or an assert");
        refused.put(StructureEdit.addAction("somewhere", "operation", Map.of()), "is not a test");
        refused.put(StructureEdit.moveAction("test[0].action[0]", 5), "is not 0 to 1");
        refused.put(StructureEdit.removeAction("setup.action[0]"), "there is no setup.action[0]");
        refused.put(StructureEdit.removeTest("test[3]"), "there is no test[3]");
        refused.put(new StructureEdit("explode", null, null, null, null, null, null), "not an edit");
        refused.put(new StructureEdit("set", null, "name", "x", null, null, null), "needs 'path'");

        refused.forEach((edit, why) -> assertThatThrownBy(() -> describe("r4", text, StructureEdit.set("test[0]", "name", "fine"),
                edit)).as(edit.toString()).isInstanceOfSatisfying(WorkbenchException.class, e -> {
            assertThat(e.kind()).isEqualTo(WorkbenchException.Kind.VALIDATION);
            assertThat(e.getMessage()).contains("Edit 2 (" + edit.op() + ")").contains(why);
        }));
    }

    @Test
    void stopTestOnFailIsAnElementOfR5Only() {
        String r5 = script().replace("\"warningOnly\":false}}", "\"warningOnly\":false}}");

        Structure edited = describe("r5", r5, StructureEdit.set("test[0].action[1]", "stopTestOnFail", "true"));

        assertThat(tree(edited.text()).path("test").get(0).path("action").get(1).path("assert").path("stopTestOnFail").asBoolean())
                .isTrue();
        assertThat(structure.schema(FhirVersion.R5).assertion()).extracting(StructureSchema.FieldSpec::name)
                .contains("stopTestOnFail");
        assertThat(structure.schema(FhirVersion.R4).assertion()).extracting(StructureSchema.FieldSpec::name)
                .doesNotContain("stopTestOnFail");
    }

    @Test
    void whatIsEditedStillPassesTheCheckOfARunAndTheSuiteSavesIt() {
        Structure edited = describe("r4", script(), StructureEdit.set("test[0].action[1]", "responseCode", "201"),
                StructureEdit.addAction("test[0]", "operation", Map.of("type", "read", "resource", "Patient", "targetId", "created")),
                StructureEdit.addAction("test[0]", "assert", Map.of("resource", "Patient")));

        CheckedTestScript checked = fixture.workbench.testScripts().check("r4", new CheckTestScript(null, edited.text()));

        assertThat(checked.problems()).isEmpty();
        assertThat(checked.state()).isEqualTo("ok");
        assertThat(checked.tests()).isEqualTo(1);
        assertThat(checked.readWarnings()).as("nothing the version module ignores").isEmpty();
    }

    // ---- the schema is held against the runner

    /** Every element the schema offers, with a value that is acceptable to it. */
    static String sample(StructureSchema.FieldSpec spec) {
        return switch (spec.type()) {
            case "boolean" -> "true";
            case "integer" -> "1";
            case "coding" -> "read";
            default -> !spec.choices().isEmpty() ? spec.choices().getFirst() : spec.refers().equals("ids") ? "patient" : "x";
        };
    }

    @Test
    void everyElementTheEditorWritesIsOneTheVersionModuleReadsWithoutIgnoringIt() {
        for (FhirVersion version : List.of(FhirVersion.R4, FhirVersion.R5)) {
            StructureSchema schema = structure.schema(version);
            Map<String, String> operation = new LinkedHashMap<>();
            schema.operation().forEach(spec -> operation.put(spec.name(), sample(spec)));
            operation.put("resource", "Patient");
            operation.put("method", "get");
            operation.put("sourceId", "patient");
            List<StructureEdit> edits = new ArrayList<>();
            edits.add(StructureEdit.addAction("test[0]", "operation", operation));
            for (StructureSchema.FieldSpec spec : schema.assertion()) {
                Map<String, String> fields = new LinkedHashMap<>();
                fields.put("responseCode", "200");
                if (spec.name().equals("compareToSourceId")) {
                    fields.put("compareToSourceExpression", "id"); // the specification: the id with exactly one of them, or none
                } else if (spec.name().startsWith("compareToSource")) {
                    fields.put("compareToSourceId", "patient");
                }
                fields.put(spec.name(), sample(spec));
                edits.add(StructureEdit.addAction("test[0]", "assert", fields));
            }
            for (StructureSchema.CheckSpec check : schema.checks()) {
                Map<String, String> fields = new LinkedHashMap<>();
                fields.put(check.name(), check.type().equals("boolean") ? "true" : check.choices().isEmpty()
                        ? (check.refers().equals("none") ? "x" : check.refers().equals("ids") ? "patient" : "example-profile")
                        : check.choices().getFirst());
                edits.add(StructureEdit.addAction("test[0]", "assert", fields));
            }
            String start = Samples.testScript("all", "Patient/pat-1", version == FhirVersion.R4
                    ? "http://example.org/fhir/StructureDefinition/x" : null); // the sample's profile is an R4 Reference
            String suite = version == FhirVersion.R4 ? "r4" : "r5";

            Structure edited = describe(suite, start, edits.toArray(StructureEdit[]::new));
            TestScriptInspector.Inspection inspection = new TestScriptInspector(versions).inspect(Body.json(edited.text()), version,
                    List.of());

            assertThat(inspection.readable()).as(version + ": " + inspection.problems()).isTrue();
            assertThat(inspection.readWarnings()).as(version + " ignores nothing the editor wrote").isEmpty();
            assertThat(inspection.testScript().fhirVersion()).isEqualTo(version);
        }
    }

    @Test
    void everyTypeOfOperationTheEditorOffersIsTheRunnersAndEveryCheckAndOperatorReadsAsTheRunnersToo() {
        for (FhirVersion version : List.of(FhirVersion.R4, FhirVersion.R5)) {
            StructureSchema schema = structure.schema(version);
            String suite = version == FhirVersion.R4 ? "r4" : "r5";
            List<StructureEdit> edits = new ArrayList<>();
            for (StructureSchema.OperationSpec type : schema.operations()) {
                edits.add(StructureEdit.addAction("test[0]", "operation", Map.of("type", type.code(), "resource", "Patient")));
            }
            for (StructureSchema.CheckSpec check : schema.checks()) {
                String value = check.type().equals("boolean") ? "true" : check.choices().isEmpty() ? "200" : check.choices().getFirst();
                edits.add(StructureEdit.addAction("test[0]", "assert", Map.of(check.name(), check.name().equals("responseCode")
                        ? "200" : value)));
                for (String operator : check.operators()) {
                    edits.add(StructureEdit.addAction("test[0]", "assert", Map.of(check.name(), value, "operator", operator)));
                }
            }
            Structure edited = describe(suite, Samples.testScript("kinds", "Patient/pat-1", null), edits.toArray(StructureEdit[]::new));
            TestScript read = versions.get(version).orElseThrow().readTestScript(Body.json(edited.text())).testScript();

            List<Operation> operations = read.tests().getFirst().actions().stream().filter(Operation.class::isInstance)
                    .map(Operation.class::cast).toList();
            assertThat(operations.stream().filter(o -> o.typeCode() != null).map(Operation::type).distinct().toList())
                    .as(version + " reads every type the editor offers as the runner's").contains(OperationType.values()[0])
                    .doesNotContain(OperationType.OTHER);
            List<Assertion> assertions = read.tests().getFirst().actions().stream().filter(Assertion.class::isInstance)
                    .map(Assertion.class::cast).toList();
            assertThat(assertions.stream().map(a -> a.check().getClass().getSimpleName()).distinct().toList())
                    .as(version + " reads every check the editor offers").hasSize(Check.class.getPermittedSubclasses().length);
            assertThat(assertions.stream().map(Assertion::operator).filter(o -> o != null).distinct().toList())
                    .as("every operator offered is read").isNotEmpty().doesNotContain(Operator.MANUAL_EVAL);
        }
    }

    @Test
    void everyResponseCodeTheEditorOffersIsReadByBothVersionsAsAResponseCheck() {
        for (FhirVersion version : List.of(FhirVersion.R4, FhirVersion.R5)) {
            String suite = version == FhirVersion.R4 ? "r4" : "r5";
            StructureSchema.CheckSpec response = structure.schema(version).checks().stream().filter(c -> c.name().equals("response"))
                    .findFirst().orElseThrow();
            for (String code : response.choices()) {
                Structure edited = describe(suite, Samples.testScript("codes", "Patient/pat-1", null),
                        StructureEdit.addAction("test[0]", "assert", Map.of("response", code)));

                TestScript read = versions.get(version).orElseThrow().readTestScript(Body.json(edited.text())).testScript();

                assertThat(read.tests().getFirst().actions().getLast()).isInstanceOfSatisfying(Assertion.class, a ->
                        assertThat(a.check()).isInstanceOfSatisfying(Check.Response.class, r -> assertThat(r.code()).isEqualTo(code)));
            }
        }
    }

    @Test
    void theRunnersChecksAreTheEditorsChecksWithTheirOperatorsAndNothingIsMissingOrMadeUp() {
        StructureSchema schema = structure.schema(FhirVersion.R4);

        assertThat(schema.checks()).extracting(StructureSchema.CheckSpec::name).containsExactlyElementsOf(
                ActionVocabulary.checks().stream().map(ActionVocabulary.CheckKind::name).toList());
        assertThat(schema.checks()).filteredOn(c -> !c.supported()).extracting(StructureSchema.CheckSpec::name)
                .containsExactly("requestMethod", "requestURL");
        assertThat(schema.checks().stream().filter(c -> c.name().equals("responseCode")).findFirst().orElseThrow().operators())
                .startsWith("equals").contains("in", "notIn");
        assertThat(schema.operators()).doesNotContain("manualEval").contains("equals", "eval");
        assertThat(schema.newOperation()).containsEntry("type", "read");
        assertThat(schema.newAssertion()).containsEntry("responseCode", "200");
        assertThat(schema.checks()).as("a check that has just been chosen starts with a value that is a value of it")
                .filteredOn(c -> c.refers().equals("none")).allSatisfy(c -> {
                    assertThat(c.example()).as(c.name()).isNotBlank();
                    if (!c.choices().isEmpty()) {
                        assertThat(c.choices()).contains(c.example());
                    }
                });
        assertThat(schema.operations()).extracting(StructureSchema.OperationSpec::code).contains("read", "create", "capabilities");
        assertThat(schema.operations().stream().filter(o -> o.code().equals("create")).findFirst().orElseThrow().needsSource()).isTrue();
    }
}
