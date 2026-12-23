package at.hl7.testing.runner.workbench.generate;

import at.hl7.testing.runner.core.model.Assertion;
import at.hl7.testing.runner.core.model.Body;
import at.hl7.testing.runner.core.model.Check;
import at.hl7.testing.runner.core.model.FhirVersion;
import at.hl7.testing.runner.core.model.HttpMethod;
import at.hl7.testing.runner.core.model.Operation;
import at.hl7.testing.runner.core.model.OperationType;
import at.hl7.testing.runner.core.model.TestScript;
import at.hl7.testing.runner.core.spi.FhirVersionRegistry;
import at.hl7.testing.runner.workbench.generator.Artifact;
import at.hl7.testing.runner.workbench.generator.ArtifactKind;
import at.hl7.testing.runner.workbench.generator.ExchangeData;
import at.hl7.testing.runner.workbench.generator.GenerationException;
import at.hl7.testing.runner.workbench.generator.GenerationRequest;
import at.hl7.testing.runner.workbench.generator.GenerationResult;
import at.hl7.testing.runner.workbench.generator.Generator;
import at.hl7.testing.runner.workbench.generator.GeneratorContractTest;
import at.hl7.testing.runner.workbench.generator.Target;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The generator of this repository that turns an exchange into a TestScript and a fixture (ADR-0034): it passes the contract
 * every generator passes, and does what its description says – the request as an operation, its body as a fixture, the
 * assertions that were chosen and nothing else.
 */
class ExchangeGeneratorTest extends GeneratorContractTest {

    static final String NEW_PATIENT = "{\"resourceType\":\"Patient\",\"name\":[{\"family\":\"Muster\"}]}";
    static final String CREATED = """
            {"resourceType":"Patient","id":"42","meta":{"versionId":"1","lastUpdated":"2026-12-23T10:00:00Z",
            "source":"#abc"},"name":[{"family":"Muster","given":["Anna","Marie"]}],"active":true}""";
    static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-23T10:00:00Z"), ZoneOffset.UTC);

    private final FhirVersionRegistry versions = FhirVersionRegistry.fromServiceLoader();

    @Override
    protected Generator generator() {
        return new ExchangeGenerator(versions, CLOCK);
    }

    @Override
    protected List<GenerationRequest> sampleRequests() {
        return List.of(
                request(FhirVersion.R4, post("Patient", NEW_PATIENT, 201, CREATED), Map.of("assertions",
                        "status\nresource-type\nvalue:name[0].family\nid-variable\ncontent-type")),
                request(FhirVersion.R5, new ExchangeData("REQ-0002", "GET", "Patient/42", Map.of("Accept",
                        List.of("application/fhir+json")), null, 200, Map.of("Content-Type", List.of("application/fhir+json")),
                        CREATED), Map.of("fixtureSource", "response")),
                request(FhirVersion.R4, new ExchangeData("REQ-0003", "GET", "Patient?name=Muster", Map.of(), null, 200,
                        Map.of(), "{\"resourceType\":\"Bundle\",\"type\":\"searchset\",\"total\":0}"), Map.of()));
    }

    // ---- helpers

    static ExchangeData post(String path, String body, int status, String response) {
        return new ExchangeData("REQ-0001", "POST", path, Map.of("Content-Type", List.of("application/fhir+json"),
                "Accept", List.of("application/fhir+json")), body, status, Map.of("Content-Type",
                List.of("application/fhir+json;charset=utf-8"), "Location", List.of("http://server/fhir/Patient/42")),
                response);
    }

    static ExchangeData exchange(String method, String path, String body, int status) {
        return new ExchangeData("REQ-0009", method, path, Map.of(), body, status, Map.of(), null);
    }

    static GenerationRequest request(FhirVersion version, ExchangeData data, Map<String, String> options) {
        return new GenerationRequest(version, List.of(), Target.exchanges(List.of(data)), options, null, Set.of());
    }

    GenerationResult generate(ExchangeData data, Map<String, String> options) {
        return generator().generate(request(FhirVersion.R4, data, options), context(10, 1_000_000));
    }

    TestScript read(GenerationResult result) {
        Artifact script = result.artifacts().stream().filter(a -> a.kind() == ArtifactKind.TESTSCRIPT).findFirst()
                .orElseThrow();
        return versions.get(script.version()).orElseThrow().readTestScript(Body.json(script.content())).testScript();
    }

    Operation operation(TestScript script) {
        return (Operation) script.tests().getFirst().actions().getFirst();
    }

    // ---- the request as an operation

    @Test
    void theMethodAndPathBecomeTheOperationAndItsParameters() {
        Map<String, List<String>> shapes = new LinkedHashMap<>();
        shapes.put("GET metadata", List.of("capabilities", "", ""));
        shapes.put("GET Patient?name=Muster&_count=5", List.of("search", "Patient", "?name=Muster&_count=5"));
        shapes.put("GET Patient", List.of("search", "Patient", ""));
        shapes.put("GET Patient/42", List.of("read", "Patient", "/42"));
        shapes.put("GET Patient/42/_history", List.of("history", "Patient", "/42/_history"));
        shapes.put("GET Patient/42/_history/2", List.of("vread", "Patient", "/42/_history/2"));
        shapes.put("GET Patient/_history", List.of("history", "Patient", "/_history"));
        shapes.put("DELETE Patient/42", List.of("delete", "Patient", "/42"));
        shapes.put("POST Patient", List.of("create", "Patient", ""));
        shapes.put("PUT Patient/42", List.of("update", "Patient", "/42"));
        shapes.put("PATCH Patient/42", List.of("patch", "Patient", "/42"));
        shapes.put("POST Patient/$validate", List.of("operation", "Patient", "/$validate"));
        shapes.put("GET Patient/42/$everything", List.of("operation", "Patient", "/42/$everything"));

        shapes.forEach((shape, expected) -> {
            String[] parts = shape.split(" ", 2);
            boolean body = parts[0].equals("POST") || parts[0].equals("PUT") || parts[0].equals("PATCH");
            ExchangeData data = exchange(parts[0], parts[1], body ? (parts[0].equals("PATCH")
                    ? "[{\"op\":\"remove\",\"path\":\"/active\"}]" : NEW_PATIENT) : null, 200);

            Operation operation = operation(read(generate(data, Map.of())));

            assertThat(operation.typeCode()).as(shape).isEqualTo(expected.get(0));
            assertThat(operation.resource()).as(shape).isEqualTo(expected.get(1).isEmpty() ? null : expected.get(1));
            assertThat(operation.params()).as(shape).isEqualTo(expected.get(2).isEmpty() ? null : expected.get(2));
            assertThat(operation.sourceId() != null).as(shape + " sends its body as a fixture").isEqualTo(body);
        });
    }

    @Test
    void aGetOperationNamesItsMethodBecauseAnOperationIsSentWithPostUnlessItSaysOtherwise() {
        GenerationResult result = generate(exchange("GET", "Patient/42/$everything", null, 200), Map.of());

        assertThat(operation(read(result)).method()).isEqualTo(HttpMethod.GET);
        assertThat(result.notes()).anyMatch(n -> n.contains("POST unless the operation says otherwise"));
    }

    @Test
    void aBundleAtTheBaseIsATransactionOrABatch() {
        String transaction = "{\"resourceType\":\"Bundle\",\"type\":\"transaction\",\"entry\":[]}";

        Operation operation = operation(read(generate(exchange("POST", "", transaction, 200), Map.of())));
        Operation batch = operation(read(generate(exchange("POST", "", transaction.replace("transaction", "batch"), 200),
                Map.of())));

        assertThat(operation.type()).isEqualTo(OperationType.TRANSACTION);
        assertThat(batch.type()).isEqualTo(OperationType.BATCH);
        assertThatThrownBy(() -> generate(exchange("POST", "", "{\"resourceType\":\"Patient\"}", 200), Map.of()))
                .isInstanceOf(GenerationException.class).hasMessageContaining("not 'POST '");
    }

    @Test
    void whatIsNotARestInteractionIsRefusedWithTheListOfWhatIsKnown() {
        assertThatThrownBy(() -> generate(exchange("GET", "some/odd/path/with/more/segments", null, 200), Map.of()))
                .isInstanceOf(GenerationException.class).hasMessageContaining("This generator knows read, vread, search")
                .hasMessageContaining("Write that TestScript by hand");
        assertThatThrownBy(() -> generate(exchange("HEAD", "Patient/1", null, 200), Map.of()))
                .isInstanceOf(GenerationException.class);
    }

    @Test
    void theAcceptAndContentTypeOfTheRequestAreKeptAsTheShorthandsOfTheTestScript() {
        Operation operation = operation(read(generate(post("Patient", NEW_PATIENT, 201, CREATED), Map.of())));

        assertThat(operation.accept()).isEqualTo("json");
        assertThat(operation.contentType()).isEqualTo("json");
    }

    // ---- the fixture

    @Test
    void theBodyOfTheRequestBecomesAFixtureNamedByTypeAndIdAndTheOperationSendsIt() {
        GenerationResult result = generate(post("Patient", CREATED, 201, CREATED), Map.of());

        Artifact fixture = result.artifacts().get(1);
        assertThat(fixture.kind()).isEqualTo(ArtifactKind.FIXTURE);
        assertThat(fixture.name()).isEqualTo("Patient-42.json");
        assertThat(fixture.content()).as("as it was sent").isEqualTo(CREATED);
        TestScript script = read(result);
        assertThat(script.fixtures()).singleElement().satisfies(f -> {
            assertThat(f.id()).isEqualTo("patient");
            assertThat(f.reference()).isEqualTo("Patient/42");
            assertThat(f.autocreate()).isFalse();
        });
        assertThat(operation(script).sourceId()).isEqualTo("patient");
    }

    @Test
    void aResourceWithoutAnIdGetsOneForTheFileAndSaysSo() {
        GenerationResult result = generate(post("Patient", NEW_PATIENT, 201, CREATED), Map.of("name", "my-create"));

        assertThat(result.artifacts().get(1).name()).isEqualTo("Patient-gen-my-create.json");
        assertThat(result.artifacts().get(1).notes()).anyMatch(n -> n.contains("has no id; it is called Patient/gen-my-create"));
        assertThat(read(result).fixtures().getFirst().reference()).isEqualTo("Patient/gen-my-create");
    }

    @Test
    void aFileNameThatIsTakenInTheSuiteIsAvoidedAndTheReferenceFollowsTheFile() {
        GenerationRequest request = new GenerationRequest(FhirVersion.R4, List.of(), Target.exchanges(List.of(post("Patient",
                CREATED, 201, CREATED))), Map.of(), null, Set.of("Patient-42.json", "Patient-42-2.json"));

        GenerationResult result = generator().generate(request, context(10, 1_000_000));

        assertThat(result.artifacts().get(1).name()).isEqualTo("Patient-42-3.json");
        assertThat(read(result).fixtures().getFirst().reference()).isEqualTo("Patient/42-3");
    }

    @Test
    void aFixtureFromTheResponseDropsWhatTheServerAssignedAndSaysSo() {
        ExchangeData read = new ExchangeData("REQ-0002", "GET", "Patient/42", Map.of(), null, 200, Map.of(), CREATED);

        GenerationResult dropped = generate(read, Map.of("fixtureSource", "response"));
        GenerationResult kept = generate(read, Map.of("fixtureSource", "response", "dropServerAssigned", "false"));

        assertThat(dropped.artifacts().get(1).content()).doesNotContain("versionId", "lastUpdated", "\"source\"", "\"meta\"")
                .contains("Muster");
        assertThat(dropped.artifacts().get(1).notes()).anyMatch(n -> n.contains("Dropped what the server assigned"));
        assertThat(kept.artifacts().get(1).content()).contains("versionId");
    }

    @Test
    void anXmlBodyIsKeptAsXmlAndTheTestScriptIsJson() {
        String xml = "<Patient xmlns=\"http://hl7.org/fhir\"><id value=\"x1\"/><active value=\"true\"/></Patient>";

        GenerationResult result = generate(new ExchangeData("REQ-1", "POST", "Patient", Map.of("Content-Type",
                List.of("application/fhir+xml")), xml, 201, Map.of(), null), Map.of());

        assertThat(result.artifacts().get(0).name()).endsWith(".json");
        assertThat(result.artifacts().get(1).name()).isEqualTo("Patient-x1.xml");
        assertThat(result.artifacts().get(1).format().name()).isEqualTo("XML");
        assertThat(operation(read(result)).contentType()).isEqualTo("xml");
    }

    @Test
    void noFixtureIsMadeWhenTheAuthorSaysNoneOrThereIsNoBody() {
        assertThat(generate(post("Patient", CREATED, 201, CREATED), Map.of("fixtureSource", "none")).artifacts())
                .hasSize(1);
        assertThat(generate(exchange("GET", "Patient/1", null, 200), Map.of()).artifacts()).hasSize(1);
        GenerationResult noBody = generate(exchange("GET", "Patient/1", null, 200), Map.of("fixtureSource", "response"));
        assertThat(noBody.artifacts()).hasSize(1);
        assertThat(noBody.notes()).anyMatch(n -> n.contains("There is no response body to make a fixture of"));
    }

    @Test
    void aPatchDocumentIsAFixtureCalledJsonPatch() {
        GenerationResult result = generate(exchange("PATCH", "Patient/42", "[{\"op\":\"remove\",\"path\":\"/active\"}]", 200),
                Map.of());

        assertThat(result.artifacts().get(1).name()).isEqualTo("JSONPatch-42.json");
        assertThat(result.artifacts().get(1).notes()).anyMatch(n -> n.contains("no resourceType"));
        assertThat(read(result).fixtures().getFirst().reference()).isEqualTo("JSONPatch/42");
    }

    // ---- the assertions

    @Test
    void onlyTheStatusIsAssertedUnlessTheAuthorChoosesMore() {
        TestScript script = read(generate(post("Patient", CREATED, 201, CREATED), Map.of()));

        assertThat(script.tests().getFirst().actions()).hasSize(2);
        Assertion status = (Assertion) script.tests().getFirst().actions().get(1);
        assertThat(status.check()).isEqualTo(new Check.ResponseCode("201"));
    }

    @Test
    void theChosenSuggestionsBecomeAssertionsInTheOrderChosenAndAnIdIsKeptInAVariable() {
        TestScript script = read(generate(post("Patient", NEW_PATIENT, 201, CREATED), Map.of("assertions",
                "status\nvalue:name[0].family\nresource-type\nid-variable")));

        List<Object> checks = script.tests().getFirst().actions().stream().skip(1).map(a -> ((Assertion) a).check())
                .map(Object.class::cast).toList();
        assertThat(checks).containsExactly(new Check.ResponseCode("201"), new Check.Expression("name[0].family"),
                new Check.Resource("Patient"));
        assertThat(script.variables()).singleElement().satisfies(v -> {
            assertThat(v.name()).isEqualTo("patientId");
            assertThat(v.expression()).isEqualTo("id");
            assertThat(v.sourceId()).isEqualTo("response");
        });
        assertThat(operation(script).responseId()).isEqualTo("response");
    }

    @Test
    void aSuggestionThatIsNoneOfTheExchangesIsRefusedWithWhatThereIs() {
        assertThatThrownBy(() -> generate(post("Patient", CREATED, 201, CREATED), Map.of("assertions", "status\nvalue:x.y")))
                .isInstanceOf(GenerationException.class).hasMessageContaining("'value:x.y' is not one of the suggestions")
                .hasMessageContaining("status");
    }

    @Test
    void notChoosingTheStatusIsSaidBecauseNothingThenChecksThatTheRequestSucceeded() {
        GenerationResult result = generate(post("Patient", CREATED, 201, CREATED), Map.of("assertions", "resource-type"));

        assertThat(result.notes()).anyMatch(n -> n.contains("The status was not chosen"));
        assertThat(result.notes()).anyMatch(n -> n.contains("only what you chose"));
    }

    // ---- provenance and inputs

    @Test
    void theDescriptionSaysItWasGeneratedFromWhatAndWhenAndNothingElseIsHidden() {
        GenerationResult result = generate(post("Patient", CREATED, 201, CREATED), Map.of());

        assertThat(result.artifacts().getFirst().content()).contains("Generated by the workbench generator 'exchange' 1.0"
                + " from the exchange REQ-0001 (POST Patient answered 201) on 2026-12-23T10:00:00Z");
    }

    @Test
    void onlyOneExchangeIsTakenAndAnythingElseIsSaidWhatToDo() {
        GenerationRequest none = new GenerationRequest(FhirVersion.R4, List.of(), Target.exchanges(List.of()), Map.of(),
                null, Set.of());

        assertThatThrownBy(() -> generator().generate(none, context(10, 1_000)))
                .isInstanceOf(GenerationException.class).hasMessageContaining("exactly one exchange");
    }

    @Test
    void theNameOfTheTestScriptIsMadeFromTheMethodTheTypeAndTheStatusOrTheOptionAndNeverBecomesAPath() {
        assertThat(generate(post("Patient", CREATED, 201, CREATED), Map.of()).artifacts().getFirst().name())
                .isEqualTo("TestScript-post-patient-201.json");
        assertThat(generate(post("Patient", CREATED, 201, CREATED), Map.of("name", "../../Etc Passwd!")).artifacts()
                .getFirst().name()).isEqualTo("TestScript-etc-passwd.json");
        assertThatThrownBy(() -> generate(post("Patient", CREATED, 201, CREATED), Map.of("name", "!!!")))
                .isInstanceOf(GenerationException.class).hasMessageContaining("no letters or digits");
    }
}
