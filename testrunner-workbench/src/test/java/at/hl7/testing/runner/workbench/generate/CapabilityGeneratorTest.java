package at.hl7.testing.runner.workbench.generate;

import at.hl7.testing.runner.core.model.Assertion;
import at.hl7.testing.runner.core.model.Body;
import at.hl7.testing.runner.core.model.Check;
import at.hl7.testing.runner.core.model.FhirVersion;
import at.hl7.testing.runner.core.model.Operation;
import at.hl7.testing.runner.core.model.TestDefinition;
import at.hl7.testing.runner.core.model.TestScript;
import at.hl7.testing.runner.core.spi.FhirVersionRegistry;
import at.hl7.testing.runner.workbench.generator.Artifact;
import at.hl7.testing.runner.workbench.generator.ArtifactKind;
import at.hl7.testing.runner.workbench.generator.GenerationException;
import at.hl7.testing.runner.workbench.generator.GenerationRequest;
import at.hl7.testing.runner.workbench.generator.GenerationResult;
import at.hl7.testing.runner.workbench.generator.Generator;
import at.hl7.testing.runner.workbench.generator.GeneratorContractTest;
import at.hl7.testing.runner.workbench.generator.Target;
import at.hl7.testing.runner.workbench.generator.TargetKind;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The generator that turns a CapabilityStatement into smoke TestScripts (ADR-0034, ADR-0028 P4): it passes the contract every
 * generator passes – with the Example Instances of the suite its TestScripts refer to stood in for by the kit – and does what its
 * description says: a TestScript for each resource type, a test for each declared interaction it can test, and notes for what it
 * cannot.
 */
class CapabilityGeneratorTest extends GeneratorContractTest {

    static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-24T10:00:00Z"), ZoneOffset.UTC);

    /** What a server declares: Patient fully, Observation read and search only, Organization with nothing to test. */
    static final String STATEMENT = """
            {"resourceType":"CapabilityStatement","status":"active","fhirVersion":"4.0.1","kind":"instance",
             "software":{"name":"Example Server","version":"2.1"},
             "implementation":{"description":"Example","url":"http://secret.example.org/fhir"},
             "rest":[{"mode":"server",
               "resource":[
                 {"type":"Patient","interaction":[{"code":"read"},{"code":"vread"},{"code":"update"},{"code":"patch"},
                   {"code":"delete"},{"code":"history-instance"},{"code":"history-type"},{"code":"create"},
                   {"code":"search-type"}],
                  "searchParam":[{"name":"family","type":"string"},{"name":"given","type":"string"}],
                  "operation":[{"name":"everything","definition":"http://example.org/OperationDefinition/everything"}]},
                 {"type":"Observation","interaction":[{"code":"read"},{"code":"search-type"},{"code":"create"}]},
                 {"type":"Organization"}],
               "interaction":[{"code":"transaction"},{"code":"history-system"}]},
              {"mode":"client","resource":[{"type":"Encounter","interaction":[{"code":"read"}]}]}]}""";

    private final FhirVersionRegistry versions = FhirVersionRegistry.fromServiceLoader();

    @Override
    protected Generator generator() {
        return new CapabilityGenerator(versions, CLOCK);
    }

    @Override
    protected List<GenerationRequest> sampleRequests() {
        return List.of(
                request(FhirVersion.R4, STATEMENT, Map.of(), Set.of("Patient-pat-1.json", "Observation-obs-1.json",
                        "TestScript-existing.json")),
                request(FhirVersion.R5, STATEMENT.replace("4.0.1", "5.0.0"), Map.of(), Set.of("Patient-pat-1.json")),
                request(FhirVersion.R4, STATEMENT, Map.of("writes", "false"), Set.of()),
                request(FhirVersion.R4, STATEMENT, Map.of("resourceTypes", "Patient"), Set.of("Patient-pat-1.xml")));
    }

    // ---- helpers

    static GenerationRequest request(FhirVersion version, String statement, Map<String, String> options, Set<String> names) {
        return new GenerationRequest(version, List.of(), Target.capabilityStatement(statement), options, null, names);
    }

    GenerationResult generate(String statement, Map<String, String> options, Set<String> names) {
        return generator().generate(request(FhirVersion.R4, statement, options, names), context(20, 1_000_000));
    }

    Artifact script(GenerationResult result, String name) {
        return result.artifacts().stream().filter(a -> a.name().equals(name)).findFirst().orElseThrow(
                () -> new AssertionError(name + " is not in " + result.artifacts().stream().map(Artifact::name).toList()));
    }

    TestScript read(Artifact artifact) {
        return versions.get(artifact.version()).orElseThrow().readTestScript(Body.json(artifact.content())).testScript();
    }

    List<String> testNames(TestScript script) {
        return script.tests().stream().map(TestDefinition::name).toList();
    }

    // ---- what is written

    @Test
    void aTestScriptForEachResourceTypeOfTheServerInterfaceAndOneForTheServerItself() {
        GenerationResult result = generate(STATEMENT, Map.of(), Set.of("Patient-pat-1.json", "Observation-obs-1.json"));

        assertThat(result.artifacts()).extracting(Artifact::name).containsExactly("TestScript-capability-patient.json",
                "TestScript-capability-observation.json", "TestScript-capability-server.json");
        assertThat(result.artifacts()).as("the suite's Example Instances are used, not copied").allMatch(
                a -> a.kind() == ArtifactKind.TESTSCRIPT);
        assertThat(result.notes()).anyMatch(n -> n.contains("declares 3 resource types (Patient, Observation, Organization)"))
                .anyMatch(n -> n.startsWith("Organization: no TestScript – the statement declares no interaction for it"))
                .anyMatch(n -> n.contains("Not exercised") && n.contains("search parameters"));
        assertThat(result.notes()).as("the client interface is not tested").noneMatch(n -> n.contains("Encounter"));
    }

    @Test
    void aResourceTypeGetsATestForEachInteractionItDeclaresThatNeedsNoMoreThanAnExampleInstance() {
        GenerationResult result = generate(STATEMENT, Map.of(), Set.of("Patient-pat-1.json"));

        TestScript patient = read(script(result, "TestScript-capability-patient.json"));

        assertThat(testNames(patient)).containsExactly("read", "vread", "update", "history-instance", "search-type",
                "history-type", "create-and-delete");
        assertThat(patient.fixtures()).satisfiesExactly(
                example -> {
                    assertThat(example.id()).isEqualTo("example");
                    assertThat(example.autocreate()).as("created before the tests").isTrue();
                    assertThat(example.autodelete()).as("the statement declares delete").isTrue();
                    assertThat(example.reference()).isEqualTo("Patient/pat-1");
                },
                created -> {
                    assertThat(created.id()).isEqualTo("new");
                    assertThat(created.autocreate()).isFalse();
                    assertThat(created.reference()).isEqualTo("Patient/pat-1");
                });
        Operation read = (Operation) patient.tests().get(0).actions().get(0);
        assertThat(read.typeCode()).isEqualTo("read");
        assertThat(read.targetId()).isEqualTo("example");
        assertThat(patient.tests().get(0).actions().get(1)).isInstanceOfSatisfying(Assertion.class,
                a -> assertThat(a.check()).isEqualTo(new Check.ResponseCode("200")));
        assertThat(patient.tests().get(0).actions().get(2)).isInstanceOfSatisfying(Assertion.class,
                a -> assertThat(a.check()).isEqualTo(new Check.Resource("Patient")));
        List<String> operations = patient.tests().get(6).actions().stream().filter(Operation.class::isInstance)
                .map(a -> ((Operation) a).typeCode()).toList();
        assertThat(operations).as("create, delete what was created, and find it gone").containsExactly("create", "delete",
                "read");
        assertThat(((Operation) patient.tests().get(5).actions().get(0)).params()).isEqualTo("/_history");
    }

    @Test
    void whatCannotBeTestedWithoutValuesOnlyTheAuthorKnowsIsSaidAndNotWritten() {
        GenerationResult result = generate(STATEMENT, Map.of(), Set.of("Patient-pat-1.json"));

        List<String> notes = script(result, "TestScript-capability-patient.json").notes();

        assertThat(notes).anyMatch(n -> n.contains("[patch] not written"))
                .anyMatch(n -> n.contains("2 search parameters are declared and not exercised"))
                .anyMatch(n -> n.contains("1 operation is declared and not exercised"))
                .anyMatch(n -> n.contains("Patient/pat-1 is used as it is"));
        assertThat(script(result, "TestScript-capability-server.json").notes()).anyMatch(
                n -> n.contains("transaction and batch") || n.contains("transaction"))
                .anyMatch(n -> n.contains("history-system"));
    }

    @Test
    void withoutAnExampleInstanceTheTestsThatNeedOneAreLeftOutAndSaidSo() {
        GenerationResult result = generate(STATEMENT, Map.of(), Set.of());

        TestScript patient = read(script(result, "TestScript-capability-patient.json"));

        assertThat(testNames(patient)).containsExactly("search-type", "history-type");
        assertThat(patient.fixtures()).isEmpty();
        assertThat(script(result, "TestScript-capability-patient.json").notes()).anyMatch(
                n -> n.contains("[read, vread, update, history-instance] not written") && n.contains(
                        "the suite has no Example Instance of Patient (a file named Patient-<id>.json"))
                .anyMatch(n -> n.startsWith("create not written") && n.contains("no Example Instance of Patient"));
    }

    @Test
    void theOptionForTestsThatWriteLeavesOutEverythingThatCreatesUpdatesOrDeletes() {
        GenerationResult result = generate(STATEMENT, Map.of("writes", "false"), Set.of("Patient-pat-1.json"));

        TestScript patient = read(script(result, "TestScript-capability-patient.json"));

        assertThat(testNames(patient)).containsExactly("search-type", "history-type");
        assertThat(patient.fixtures()).isEmpty();
        assertThat(script(result, "TestScript-capability-patient.json").notes()).anyMatch(
                n -> n.contains("the option for tests that write is off"));
    }

    @Test
    void aStatementThatDeclaresNoDeleteLeavesWhatTheTestScriptCreatesAndSaysSo() {
        GenerationResult result = generate(STATEMENT, Map.of(), Set.of("Observation-obs-1.json"));

        TestScript observation = read(script(result, "TestScript-capability-observation.json"));

        assertThat(testNames(observation)).containsExactly("read", "search-type", "create");
        assertThat(observation.fixtures().getFirst().autodelete()).isFalse();
        assertThat(script(result, "TestScript-capability-observation.json").notes()).anyMatch(
                n -> n.contains("declares no delete") && n.contains("stays on the server"));
    }

    @Test
    void anXmlExampleInstanceIsSentAndAskedForAsXml() {
        GenerationResult result = generate(STATEMENT, Map.of("resourceTypes", "Patient"), Set.of("Patient-pat-1.xml"));

        TestScript patient = read(script(result, "TestScript-capability-patient.json"));

        assertThat(patient.tests().stream().flatMap(t -> t.actions().stream()).filter(Operation.class::isInstance)
                .map(a -> (Operation) a)).allSatisfy(op -> assertThat(op.accept()).isIn("xml", "application/fhir+xml"));
        assertThat(script(result, "TestScript-capability-patient.json").notes()).anyMatch(n -> n.contains("is XML"));
    }

    @Test
    void theResourceTypesOptionNarrowsTheResultAndLeavesOutTheTestScriptOfTheServer() {
        GenerationResult result = generate(STATEMENT, Map.of("resourceTypes", "Observation\n Patient \n"),
                Set.of("Patient-pat-1.json"));

        assertThat(result.artifacts()).extracting(Artifact::name).containsExactly("TestScript-capability-patient.json",
                "TestScript-capability-observation.json");
        assertThatThrownBy(() -> generate(STATEMENT, Map.of("resourceTypes", "Patient\nDevice"), Set.of()))
                .isInstanceOf(GenerationException.class).hasMessageContaining("declares no resource type [Device]")
                .hasMessageContaining("[Patient, Observation, Organization]");
    }

    @Test
    void aNameThatIsTakenGetsANumberAndTheExampleInstanceIsNotMistakenForATestScript() {
        GenerationResult result = generate(STATEMENT, Map.of("resourceTypes", "Patient"), Set.of("Patient-pat-1.json",
                "TestScript-capability-patient.json", "TestScript-capability-patient-2.json"));

        assertThat(result.artifacts()).extracting(Artifact::name).containsExactly("TestScript-capability-patient-3.json");
        assertThat(read(result.artifacts().getFirst()).id()).isEqualTo("capability-patient-3");
        assertThatThrownBy(() -> generate("{\"resourceType\":\"CapabilityStatement\",\"rest\":[{\"mode\":\"server\","
                + "\"resource\":[{\"type\":\"TestScript\",\"interaction\":[{\"code\":\"read\"},{\"code\":\"create\"}]}]}]}",
                Map.of("resourceTypes", "TestScript"), Set.of("TestScript-capability-patient.json")))
                .as("the files of TestScripts are not taken for Example Instances of the type TestScript")
                .isInstanceOf(GenerationException.class).hasMessageContaining("no Example Instance of TestScript");
    }

    @Test
    void theStatementIsReadAsXmlToo() {
        String xml = """
                <CapabilityStatement xmlns="http://hl7.org/fhir"><status value="active"/><fhirVersion value="4.0.1"/>
                  <rest><mode value="server"/>
                    <resource><type value="Patient"/><interaction><code value="read"/></interaction>
                      <interaction><code value="search-type"/></interaction></resource></rest></CapabilityStatement>""";

        GenerationResult result = generate(xml, Map.of(), Set.of());

        assertThat(result.artifacts()).extracting(Artifact::name).containsExactly("TestScript-capability-patient.json",
                "TestScript-capability-server.json");
        assertThat(testNames(read(result.artifacts().getFirst()))).containsExactly("search-type");
    }

    @Test
    void whatIsNotAUsableCapabilityStatementIsRefusedWithAReasonTheAuthorCanAct() {
        assertThatThrownBy(() -> generate("not json or xml", Map.of(), Set.of())).isInstanceOf(GenerationException.class)
                .hasMessageContaining("neither a JSON nor an XML resource");
        assertThatThrownBy(() -> generate("{\"resourceType\":\"Patient\"}", Map.of(), Set.of()))
                .hasMessageContaining("a Patient, not a CapabilityStatement");
        assertThatThrownBy(() -> generate("{\"resourceType\":\"CapabilityStatement\",\"rest\":[{\"mode\":\"client\"}]}",
                Map.of(), Set.of())).hasMessageContaining("declares no server interface");
        assertThatThrownBy(() -> generator().generate(new GenerationRequest(FhirVersion.R4, List.of(), Target.of(
                TargetKind.CAPABILITY_STATEMENT, "http://server/metadata"),
                Map.of(), null, Set.of()), context(10, 100_000))).hasMessageContaining("takes the text of a CapabilityStatement");
    }

    @Test
    void aServerThatDeclaresNoResourceHasItsOwnInterfaceTested() {
        GenerationResult result = generate("{\"resourceType\":\"CapabilityStatement\",\"rest\":[{\"mode\":\"server\"}]}",
                Map.of(), Set.of());

        assertThat(result.artifacts()).extracting(Artifact::name).containsExactly("TestScript-capability-server.json");
        assertThat(testNames(read(result.artifacts().getFirst()))).containsExactly("capabilities");
    }

    @Test
    void aStatementOfAnotherFhirVersionIsNotedNotRefused() {
        GenerationResult result = generator().generate(request(FhirVersion.R5, STATEMENT, Map.of("resourceTypes",
                "Observation"), Set.of()), context(10, 1_000_000));

        assertThat(result.notes()).anyMatch(n -> n.contains("The statement says FHIR 4.0.1, the TestScripts are for FHIR R5"));
    }

    @Test
    void theUrlOfTheServerInTheStatementIsNeverCopied() {
        GenerationResult result = generate(STATEMENT, Map.of(), Set.of("Patient-pat-1.json"));

        assertThat(result.artifacts()).allSatisfy(a -> assertThat(a.content()).doesNotContain("secret.example.org")
                .contains("Example Server 2.1")).allSatisfy(a -> assertThat(a.notes().toString()).doesNotContain("secret"));
        assertThat(result.notes().toString()).doesNotContain("secret.example.org");
    }

    @Test
    void moreTestScriptsThanTheLimitAllowsIsRefusedWithTheOptionThatNarrowsIt() {
        assertThatThrownBy(() -> generator().generate(request(FhirVersion.R4, STATEMENT, Map.of(), Set.of()), context(2, 1_000_000)))
                .isInstanceOf(GenerationException.class).hasMessageContaining("more than the limit of 2")
                .hasMessageContaining("resourceTypes");
    }
}
