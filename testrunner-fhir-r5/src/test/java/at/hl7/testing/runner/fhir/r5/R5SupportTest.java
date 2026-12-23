package at.hl7.testing.runner.fhir.r5;

import at.hl7.testing.runner.core.evaluate.EvaluatedValue;
import at.hl7.testing.runner.core.evaluate.Evaluation;
import at.hl7.testing.runner.core.evaluate.EvaluationKind;
import at.hl7.testing.runner.core.evaluate.ExpressionEvaluator;
import at.hl7.testing.runner.core.model.Action;
import at.hl7.testing.runner.core.model.Assertion;
import at.hl7.testing.runner.core.model.Body;
import at.hl7.testing.runner.core.model.CapabilityRequirement;
import at.hl7.testing.runner.core.model.Check;
import at.hl7.testing.runner.core.model.Destination;
import at.hl7.testing.runner.core.model.FhirVersion;
import at.hl7.testing.runner.core.model.FixtureDefinition;
import at.hl7.testing.runner.core.model.HttpMethod;
import at.hl7.testing.runner.core.model.Operation;
import at.hl7.testing.runner.core.model.Operator;
import at.hl7.testing.runner.core.model.ProfileDeclaration;
import at.hl7.testing.runner.core.model.RequestHeader;
import at.hl7.testing.runner.core.model.TestDefinition;
import at.hl7.testing.runner.core.model.TestScript;
import at.hl7.testing.runner.core.model.VariableDefinition;
import at.hl7.testing.runner.core.spi.AuthoringInfo;
import at.hl7.testing.runner.core.spi.TestReportContent;
import at.hl7.testing.runner.testsupport.SampleData;
import ca.uhn.fhir.context.FhirContext;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

class R5SupportTest {

    final R5Support support = new R5Support();

    static Body r5(String file) throws IOException {
        return Body.json(Files.readString(SampleData.testScript(SampleData.r5(), file)));
    }

    @ParameterizedTest
    @ValueSource(strings = {"TestScript-testscript-patient-create-at-core.json", "TestScript-testscript-patient-update-at-core.json"})
    void readsTheR5SamplesExactly(String file) throws IOException {
        assertThat(support.check(r5(file)).exact()).isTrue();
        assertThat(support.readTestScript(r5(file)).testScript().fhirVersion()).isEqualTo(FhirVersion.R5);
    }

    /** The R5 sample TestScripts: what the encoder is tested on. */
    static Stream<Path> writableTestScripts() throws IOException {
        return Stream.concat(Files.list(SampleData.r5().resolve("Test_Scripts")),
                Stream.of(SampleData.testScript(SampleData.samples(), "TestScript-testscript-delete.json")));
    }

    @ParameterizedTest
    @MethodSource("writableTestScripts")
    void aWrittenTestScriptReadsBackAsTheModelItWasWrittenFrom(Path file) throws IOException {
        TestScript original = support.readTestScript(Body.json(Files.readString(file))).testScript();

        Body written = support.writeTestScript(original, AuthoringInfo.draft());

        assertThat(support.check(written).exact()).as("a valid R5 TestScript, nothing ignored").isTrue();
        assertThat(support.readTestScript(written).testScript()).isEqualTo(original);
    }

    @Test
    void writesEveryKindOfCheckAndOperationAndReadsThemBack() {
        TestScript model = everything(FhirVersion.R5);

        Body written = support.writeTestScript(model, AuthoringInfo.draft());

        assertThat(support.check(written).exact()).isTrue();
        assertThat(support.readTestScript(written).testScript()).isEqualTo(model);
    }

    @Test
    void writesTheProfileAsACanonicalWithItsIdOnTheElementAndStopTestOnFailAlways() {
        TestScript model = TestScript.builder(FhirVersion.R5).name("Ts")
                .profiles(List.of(new ProfileDeclaration("my-profile", "http://example.org/StructureDefinition/p")))
                .tests(List.of(new TestDefinition("t", null, List.of(
                        Operation.builder().type("read").resource("Patient").params("/1").build(),
                        Assertion.builder(new Check.ResponseCode("200")).build(),
                        Assertion.builder(new Check.ResponseCode("200")).stopTestOnFail(true).build()))))
                .build();

        org.hl7.fhir.r5.model.TestScript resource = FhirContext.forR5Cached().newJsonParser()
                .parseResource(org.hl7.fhir.r5.model.TestScript.class, support.writeTestScript(model,
                        AuthoringInfo.draft().withStatus("active")).text());

        assertThat(resource.getProfile()).singleElement().satisfies(p -> {
            assertThat(p.getValue()).isEqualTo("http://example.org/StructureDefinition/p");
            assertThat(p.getId()).isEqualTo("my-profile");
        });
        assertThat(resource.hasUrl()).as("optional from R5 on").isFalse();
        assertThat(resource.getStatus()).isEqualTo(org.hl7.fhir.r5.model.Enumerations.PublicationStatus.ACTIVE);
        List<Boolean> stops = resource.getTestFirstRep().getAction().stream().filter(a -> a.hasAssert())
                .map(a -> a.getAssert().getStopTestOnFail()).toList();
        assertThat(stops).as("mandatory in R5, so always written").containsExactly(false, true);
        assertThat(resource.getTestFirstRep().getActionFirstRep().getOperation().getType().getSystem())
                .isEqualTo("http://terminology.hl7.org/CodeSystem/testscript-operation-codes");
    }

    @Test
    void writesWhatOnlyR5Has() {
        TestScript model = TestScript.builder(FhirVersion.R5).url("http://x").name("x")
                .tests(List.of(new TestDefinition("t", null, List.of(
                        Operation.builder().type("read").resource("Patient").params("/1").build(),
                        Assertion.builder(new Check.Response("badRequest", 400)).build(),
                        Assertion.builder(new Check.Expression("Patient.id")).operator(Operator.MANUAL_EVAL).build()))))
                .build();

        assertThat(support.readTestScript(support.writeTestScript(model, AuthoringInfo.draft())).testScript())
                .isEqualTo(model);
    }

    @Test
    void anR4ModelIsRetargetedToR5WhenWrittenByTheR5Module() {
        TestScript read = support.readTestScript(support.writeTestScript(everything(FhirVersion.R4),
                AuthoringInfo.draft())).testScript();

        assertThat(read.fhirVersion()).isEqualTo(FhirVersion.R5);
        assertThat(read).isEqualTo(everything(FhirVersion.R5));
    }

    /** A TestScript with every check, operation, fixture, variable, capability and destination the model has. */
    static TestScript everything(FhirVersion version) {
        List<Action> actions = new ArrayList<>();
        actions.add(Operation.builder().type("create").resource("Patient").label("L").description("D").accept("json")
                .contentType("xml").encodeRequestUrl(false).method(HttpMethod.POST).params("?x=1")
                .requestHeaders(List.of(new RequestHeader("Prefer", "return=minimal"))).requestId("rq")
                .responseId("rs").sourceId("fx").targetId("tg").url("http://example.org/fhir/Patient")
                .destination(2).build());
        for (Check check : List.of(new Check.ContentType("json"), new Check.Expression("Patient.id"),
                new Check.HeaderField("ETag"), new Check.MinimumId("fx"), new Check.NavigationLinks(true),
                new Check.Path("/Patient/id/@value"), new Check.RequestMethod("post"),
                new Check.RequestUrl("http://example.org"), new Check.Resource("Patient"),
                new Check.Response("unprocessableContent", 422), new Check.ResponseCode("200,201"),
                new Check.ValidateProfile("p"))) {
            actions.add(Assertion.builder(check).label("l").description("d").direction("response")
                    .operator(Operator.NOT_EQUALS).value("v").sourceId("rs").warningOnly(true).stopTestOnFail(true)
                    .build());
        }
        actions.add(Assertion.builder(new Check.Expression("Patient.id")).direction("request").operator(Operator.EQUALS)
                .compareToSourceId("rs").compareToSourceExpression("Patient.id").build());
        return TestScript.builder(version).id("every").url("http://example.org/TestScript/every").name("Every")
                .title("Everything").destinations(List.of(new Destination(1, "FHIR-Server"), new Destination(2, null)))
                .capabilities(List.of(new CapabilityRequirement(true, false, "needs read",
                        "http://example.org/CapabilityStatement/c", List.of("http://a", "http://b"), 1)))
                .fixtures(List.of(new FixtureDefinition("fx", true, true, "Patient/example")))
                .profiles(List.of(new ProfileDeclaration("p", "http://example.org/StructureDefinition/p")))
                .variables(List.of(new VariableDefinition("v", "dv", "Patient.id", null, null, "rs", "hint")))
                .setup(List.of(Operation.builder().type("update").resource("Patient").sourceId("fx").build()))
                .tests(List.of(new TestDefinition("t", "a test", actions)))
                .teardown(List.of(Operation.builder().type("delete").resource("Patient").params("/1").build()))
                .build();
    }

    @Test
    void mapsTheCanonicalProfileWithTheIdOfThePrimitiveExtension() throws IOException {
        TestScript ts = support.readTestScript(r5("TestScript-testscript-patient-update-at-core.json")).testScript();

        // R5: TestScript.profile is a canonical, its id comes from _profile
        assertThat(ts.profiles()).singleElement().satisfies(p -> {
            assertThat(p.id()).isEqualTo("at-core-patient-profile");
            assertThat(p.canonical()).isEqualTo("https://fhir.hl7.at/core/r5/StructureDefinition/at-core-patient");
        });
        Assertion setupAssert = (Assertion) ts.setup().get(1);
        assertThat(setupAssert.stopTestOnFail()).isTrue();
    }

    @Test
    void mapsTheRequiredCapabilitiesOfTheMetadata() throws IOException {
        Body delete = Body.json(Files.readString(SampleData.testScript(SampleData.samples(), "TestScript-testscript-delete.json")));

        TestScript ts = support.readTestScript(delete).testScript();

        assertThat(ts.capabilities()).singleElement().satisfies(c -> {
            assertThat(c.required()).isTrue();
            assertThat(c.validated()).isFalse();
            assertThat(c.description()).isEqualTo("Patient Update, Read and Delete Operations");
            assertThat(c.capabilities()).isEqualTo("http://hl7.org/fhir/CapabilityStatement/example");
            assertThat(c.links()).hasSize(3).first().isEqualTo("http://hl7.org/fhir/http.html#delete");
        });
        assertThat(ts.destinations()).isEmpty();
    }

    /** The multi-system example of the specification, shortened: two destinations, a capability for each. */
    @Test
    void mapsSeveralDestinationsAndTheDestinationOfEachCapability() {
        Body multisystem = Body.json("""
                {"resourceType":"TestScript","id":"multisystem","url":"http://example.org/TestScript/multisystem",
                 "name":"Multisystem","status":"draft",
                 "origin":[{"index":1,"profile":{"code":"FHIR-Client"}}],
                 "destination":[{"index":1,"profile":{"code":"FHIR-Server"},"url":"http://acme.com/fhir/test"},
                                {"index":2,"profile":{"code":"FHIR-Server"}}],
                 "metadata":{"capability":[
                   {"required":true,"validated":false,"origin":[1],"destination":1,
                    "capabilities":"http://hl7.org/fhir/CapabilityStatement/example"},
                   {"required":true,"validated":false,"origin":[1],"destination":2,
                    "capabilities":"http://hl7.org/fhir/CapabilityStatement/example"}]},
                 "test":[{"name":"read","action":[
                   {"operation":{"type":{"system":"http://terminology.hl7.org/CodeSystem/testscript-operation-codes",
                     "code":"read"},"resource":"Patient","encodeRequestUrl":true,"origin":1,"destination":2,
                     "params":"/example"}}]}]}""");

        TestScript ts = support.readTestScript(multisystem).testScript();

        assertThat(ts.destinations()).containsExactly(new Destination(1, "FHIR-Server"),
                new Destination(2, "FHIR-Server"));
        assertThat(ts.capabilities()).extracting(c -> c.destination()).containsExactly(1, 2);
        assertThat(((Operation) ts.tests().getFirst().actions().getFirst()).destination()).isEqualTo(2);
    }

    @Test
    void writesAValidR5TestReportWithTheTestScriptAsCanonical() {
        TestReportContent content = new TestReportContent("run-02", "run/02", "TS", "http://example.org/TestScript/ts",
                "pending", null, "tester", java.time.Instant.parse("2026-10-26T10:00:00Z"), List.of(),
                List.of(new TestReportContent.Action(false, "skip", "The server does not support ...", null)),
                List.of(new TestReportContent.Test("t", List.of(
                        new TestReportContent.Action(false, "skip", "Skipped: the server lacks a capability", null)))),
                List.of());

        org.hl7.fhir.r5.model.TestReport report = ca.uhn.fhir.context.FhirContext.forR5Cached().newJsonParser()
                .parseResource(org.hl7.fhir.r5.model.TestReport.class, support.testReport(content).text());

        assertThat(report.getTestScript()).isEqualTo("http://example.org/TestScript/ts");
        assertThat(report.getResult()).isEqualTo(org.hl7.fhir.r5.model.TestReport.TestReportResult.PENDING);
        assertThat(report.hasScore()).isFalse();
        assertThat(report.hasParticipant()).as("nothing was sent").isFalse();
        assertThat(report.hasTeardown()).isFalse();
        assertThat(report.getTestFirstRep().getActionFirstRep().getOperation().getResult().toCode()).isEqualTo("skip");
    }

    @Test
    void canonicalWithoutIdIsAddressedByItsLastSegment() {
        Body content = Body.json("""
                {"resourceType":"TestScript","name":"x","status":"active",
                 "profile":["http://example.org/StructureDefinition/my-patient|1.0"]}""");

        assertThat(support.readTestScript(content).testScript().profiles().getFirst().id()).isEqualTo("my-patient");
    }

    @Test
    void theExpressionEvaluatorShowsWhatTheEngineOfTheVersionMakesOfAnExpression() {
        ExpressionEvaluator evaluator = new ExpressionEvaluator(support.fhirPath());
        Body patient = Body.json("""
                {"resourceType":"Patient","id":"p1","active":true,"birthDate":"1990-05-17",
                 "name":[{"family":"Bucher","given":["Andreas","Karl"]}]}""");

        assertThat(evaluator.evaluate(EvaluationKind.FHIRPATH, patient, "Patient.name.family").values())
                .containsExactly(new EvaluatedValue("string", "Bucher"));
        assertThat(evaluator.evaluate(EvaluationKind.FHIRPATH, patient, "Patient.birthDate").values())
                .containsExactly(new EvaluatedValue("date", "1990-05-17"));
        assertThat(evaluator.evaluate(EvaluationKind.FHIRPATH, patient, "Patient.active").values())
                .containsExactly(new EvaluatedValue("boolean", "true"));
        assertThat(evaluator.evaluate(EvaluationKind.FHIRPATH, patient, "Patient.name.given.count()").values())
                .containsExactly(new EvaluatedValue("integer", "2"));
        assertThat(evaluator.evaluate(EvaluationKind.FHIRPATH, patient, "Patient.name").values())
                .singleElement().satisfies(name -> {
                    assertThat(name.type()).isEqualTo("element");
                    assertThat(name.text()).contains("\"family\":\"Bucher\"");
                });
        assertThat(evaluator.evaluate(EvaluationKind.FHIRPATH, patient, "Patient.gender").values()).isEmpty();
        assertThat(evaluator.evaluate(EvaluationKind.JSONPATH, patient, "$.name[0].given[1]").values())
                .containsExactly(new EvaluatedValue("text", "Karl"));
    }

    @Test
    void theNarrativeOfR5HasNoValueAndTheEvaluatorShowsItAsTheTextNullInsteadOfFailing() {
        ExpressionEvaluator evaluator = new ExpressionEvaluator(support.fhirPath());
        Body patient = Body.json("{\"resourceType\":\"Patient\",\"text\":{\"status\":\"generated\","
                + "\"div\":\"<div xmlns=\\\"http://www.w3.org/1999/xhtml\\\">Generated Narrative</div>\"}}");

        Evaluation div = evaluator.evaluate(EvaluationKind.FHIRPATH, patient, "Patient.text.div");

        // found by the server lab (ADR-0027): R5 gives no value for the narrative, an assertion on it sees 'null'
        assertThat(div.succeeded()).isTrue();
        assertThat(div.values()).containsExactly(new EvaluatedValue("string", "null"));
    }

    @Test
    void theEngineOfTheVersionRejectsOfTypeAndTheEvaluatorSaysSoInsteadOfFindingNothing() {
        ExpressionEvaluator evaluator = new ExpressionEvaluator(support.fhirPath());
        Body patient = Body.json("{\"resourceType\":\"Patient\",\"name\":[{\"family\":\"Bucher\"}]}");

        Evaluation ofType = evaluator.evaluate(EvaluationKind.FHIRPATH, patient, "Patient.name.ofType(HumanName)");
        Evaluation is = evaluator.evaluate(EvaluationKind.FHIRPATH, patient, "Patient.name.first() is HumanName");

        // found by the server lab (ADR-0027): `ofType` is not a function of the HAPI engines of R4 and R5, `is` is
        assertThat(ofType.succeeded()).isFalse();
        assertThat(ofType.error()).startsWith("Expression 'Patient.name.ofType(HumanName)' cannot be evaluated: ")
                .containsIgnoringCase("ofType");
        assertThat(is.values()).containsExactly(new EvaluatedValue("boolean", "true"));
    }

    @Test
    void anR4TestScriptIsNotAnExactR5TestScript() throws IOException {
        Body r4 = Body.json(Files.readString(SampleData.testScript(SampleData.r4(), "TestScript-testscript-patient-update-at-core.json")));

        assertThat(support.check(r4).exact()).isFalse();
    }
}
