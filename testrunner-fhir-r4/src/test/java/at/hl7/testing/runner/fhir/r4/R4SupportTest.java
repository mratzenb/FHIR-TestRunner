package at.hl7.testing.runner.fhir.r4;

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
import at.hl7.testing.runner.core.model.FhirTemporal;
import at.hl7.testing.runner.core.model.FhirVersion;
import at.hl7.testing.runner.core.model.FixtureDefinition;
import at.hl7.testing.runner.core.model.HttpMethod;
import at.hl7.testing.runner.core.model.Operation;
import at.hl7.testing.runner.core.model.OperationType;
import at.hl7.testing.runner.core.model.Operator;
import at.hl7.testing.runner.core.model.ProfileDeclaration;
import at.hl7.testing.runner.core.model.RequestHeader;
import at.hl7.testing.runner.core.model.TestDefinition;
import at.hl7.testing.runner.core.model.TestScript;
import at.hl7.testing.runner.core.model.VariableDefinition;
import at.hl7.testing.runner.core.spi.AuthoringInfo;
import at.hl7.testing.runner.core.spi.TestReportContent;
import at.hl7.testing.runner.core.spi.TestScriptFormatException;
import at.hl7.testing.runner.testsupport.SampleData;
import ca.uhn.fhir.context.FhirContext;
import org.hl7.fhir.r4.model.Enumerations;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class R4SupportTest {

    final R4Support support = new R4Support();

    static Body read(Path file) throws IOException {
        return Body.json(Files.readString(file));
    }

    /** Every sample TestScript written in R4; samples/TestScript-testscript-delete.json is R5. */
    static Stream<Path> r4TestScripts() throws IOException {
        return Stream.concat(Files.list(SampleData.r4().resolve("Test_Scripts")),
                Files.list(SampleData.samples().resolve("Test_Scripts"))
                        .filter(f -> !f.getFileName().toString().equals(R5_SAMPLE)));
    }

    static final String R5_SAMPLE = "TestScript-testscript-delete.json";

    @ParameterizedTest
    @MethodSource("r4TestScripts")
    void readsEverySampleR4TestScriptExactly(Path file) throws IOException {
        Body content = read(file);

        assertThat(support.check(content).errors()).as("errors").isEmpty();
        TestScript testScript = support.readTestScript(content).testScript();
        assertThat(testScript.fhirVersion()).isEqualTo(FhirVersion.R4);
        assertThat(testScript.tests()).isNotEmpty();
    }

    /** The sample TestScripts and the one that has several destinations: what the encoder is tested on. */
    static Stream<Path> writableTestScripts() throws IOException {
        return Stream.concat(r4TestScripts(), Files.list(SampleData.root().resolve("several-servers/Test_Scripts")));
    }

    @ParameterizedTest
    @MethodSource("writableTestScripts")
    void aWrittenTestScriptReadsBackAsTheModelItWasWrittenFrom(Path file) throws IOException {
        TestScript original = support.readTestScript(read(file)).testScript();

        Body written = support.writeTestScript(original, AuthoringInfo.draft());

        assertThat(support.check(written).exact()).as("a valid R4 TestScript, nothing ignored").isTrue();
        TestScript again = support.readTestScript(written).testScript();
        assertThat(again).isEqualTo(original);
    }

    @Test
    void writesWhatAValidTestScriptNeedsBesidesTheModel() {
        TestScript model = TestScript.builder(FhirVersion.R4).url("http://example.org/TestScript/ts").name("Ts").build();
        AuthoringInfo info = AuthoringInfo.draft().withStatus("active").withDescription("Generated from REQ-0001")
                .withPublisher("HL7 Austria").withDate(Instant.parse("2026-12-23T12:34:56Z"));

        org.hl7.fhir.r4.model.TestScript resource = FhirContext.forR4Cached().newJsonParser()
                .parseResource(org.hl7.fhir.r4.model.TestScript.class, support.writeTestScript(model, info).text());

        assertThat(resource.getUrl()).isEqualTo("http://example.org/TestScript/ts");
        assertThat(resource.getName()).isEqualTo("Ts");
        assertThat(resource.getStatus()).isEqualTo(Enumerations.PublicationStatus.ACTIVE);
        assertThat(resource.getDescription()).isEqualTo("Generated from REQ-0001");
        assertThat(resource.getPublisher()).isEqualTo("HL7 Austria");
        assertThat(resource.getDateElement().getValueAsString()).startsWith("2026-12-23T12:34:56");
    }

    @Test
    void theInfoSuppliesTheUrlAndNameOnlyWhereTheModelHasNone() {
        AuthoringInfo info = AuthoringInfo.draft().withIdentity("http://example.org/TestScript/default", "Default");

        TestScript fromInfo = support.readTestScript(support.writeTestScript(
                TestScript.builder(FhirVersion.R4).build(), info)).testScript();
        TestScript own = support.readTestScript(support.writeTestScript(TestScript.builder(FhirVersion.R4)
                .url("http://example.org/TestScript/own").name("Own").build(), info)).testScript();

        assertThat(fromInfo.url()).isEqualTo("http://example.org/TestScript/default");
        assertThat(fromInfo.name()).isEqualTo("Default");
        assertThat(own.url()).isEqualTo("http://example.org/TestScript/own");
        assertThat(own.name()).isEqualTo("Own");
    }

    @Test
    void aTestScriptWithoutTheUrlR4RequiresCannotBeWritten() {
        TestScript model = TestScript.builder(FhirVersion.R4).name("Ts").build();

        assertThatThrownBy(() -> support.writeTestScript(model, AuthoringInfo.draft()))
                .isInstanceOf(TestScriptFormatException.class).hasMessageContaining("TestScript.url is required");
        assertThatThrownBy(() -> support.writeTestScript(TestScript.builder(FhirVersion.R4).url("http://x").build(),
                AuthoringInfo.draft())).isInstanceOf(TestScriptFormatException.class)
                .hasMessageContaining("TestScript.name is required");
    }

    @Test
    void writesEveryKindOfCheckAndOperationAndReadsThemBack() {
        TestScript model = everything(FhirVersion.R4, false);

        Body written = support.writeTestScript(model, AuthoringInfo.draft());

        assertThat(support.check(written).exact()).isTrue();
        assertThat(support.readTestScript(written).testScript()).isEqualTo(model);
    }

    @Test
    void whatR4CannotExpressIsAnErrorThatNamesTheElement() {
        TestScript stops = withAssertion(Assertion.builder(new Check.ResponseCode("200")).stopTestOnFail(true).build());
        TestScript badRequest = withAssertion(Assertion.builder(new Check.Response("badRequest", 400)).build());
        TestScript manual = withAssertion(Assertion.builder(new Check.Expression("Patient.id"))
                .operator(Operator.MANUAL_EVAL).build());

        assertThatThrownBy(() -> support.writeTestScript(stops, AuthoringInfo.draft()))
                .isInstanceOf(TestScriptFormatException.class)
                .hasMessageContaining("TestScript.test 't', action 2 assert")
                .hasMessageContaining("assert.stopTestOnFail does not exist in FHIR R4");
        assertThatThrownBy(() -> support.writeTestScript(badRequest, AuthoringInfo.draft()))
                .isInstanceOf(TestScriptFormatException.class)
                .hasMessageContaining("TestScript.test 't', action 2 assert.response 'badRequest' cannot be written in FHIR R4");
        assertThatThrownBy(() -> support.writeTestScript(manual, AuthoringInfo.draft()))
                .isInstanceOf(TestScriptFormatException.class)
                .hasMessageContaining(".operator 'manualEval' cannot be written in FHIR R4");
    }

    @Test
    void aTeardownHoldsOperationsOnlyAndAContainedFixtureCannotBeWritten() {
        TestScript teardown = TestScript.builder(FhirVersion.R4).url("http://x").name("x")
                .teardown(List.of(Assertion.builder(new Check.ResponseCode("200")).build())).build();
        TestScript contained = TestScript.builder(FhirVersion.R4).url("http://x").name("x")
                .fixtures(List.of(new FixtureDefinition("f", false, false, "#patient"))).build();

        assertThatThrownBy(() -> support.writeTestScript(teardown, AuthoringInfo.draft()))
                .hasMessageContaining("TestScript.teardown, action 1: a teardown holds operations only");
        assertThatThrownBy(() -> support.writeTestScript(contained, AuthoringInfo.draft()))
                .hasMessageContaining("TestScript.fixture 'f'.resource.reference '#patient' names a contained resource");
    }

    @Test
    void anR5ModelIsRetargetedToR4WhenWrittenByTheR4Module() throws IOException {
        TestScript r5 = TestScript.builder(FhirVersion.R5).url("http://x").name("x")
                .profiles(List.of(new ProfileDeclaration("p", "http://example.org/StructureDefinition/p"))).build();

        TestScript read = support.readTestScript(support.writeTestScript(r5, AuthoringInfo.draft())).testScript();

        assertThat(read.fhirVersion()).isEqualTo(FhirVersion.R4);
        assertThat(read.profiles()).isEqualTo(r5.profiles());
    }

    /** A TestScript with every check, operation, fixture, variable, capability and destination the model has. */
    static TestScript everything(FhirVersion version, boolean stopTestOnFail) {
        List<Action> actions = new java.util.ArrayList<>();
        actions.add(Operation.builder().type("create").resource("Patient").label("L").description("D").accept("json")
                .contentType("xml").encodeRequestUrl(false).method(HttpMethod.POST).params("?x=1")
                .requestHeaders(List.of(new RequestHeader("Prefer", "return=minimal"))).requestId("rq")
                .responseId("rs").sourceId("fx").targetId("tg").url("http://example.org/fhir/Patient")
                .destination(2).build());
        actions.add(Operation.builder().type("read").resource("Patient").params("/1").build());
        for (Check check : List.of(new Check.ContentType("json"), new Check.Expression("Patient.id"),
                new Check.HeaderField("ETag"), new Check.MinimumId("fx"), new Check.NavigationLinks(true),
                new Check.NavigationLinks(false), new Check.Path("/Patient/id/@value"), new Check.RequestMethod("post"),
                new Check.RequestUrl("http://example.org"), new Check.Resource("Patient"),
                new Check.Response("okay", 200), new Check.ResponseCode("200,201"), new Check.ValidateProfile("p"))) {
            actions.add(Assertion.builder(check).label("l").description("d").direction("response")
                    .operator(Operator.NOT_EQUALS).value("v").sourceId("rs").warningOnly(true)
                    .stopTestOnFail(stopTestOnFail).build());
        }
        actions.add(Assertion.builder(new Check.Expression("Patient.id")).direction("request").operator(Operator.EQUALS)
                .compareToSourceId("rs").compareToSourceExpression("Patient.id").build());
        actions.add(Assertion.builder(new Check.Path("/a")).operator(Operator.IN).compareToSourceId("rs")
                .compareToSourcePath("/b").build());
        return TestScript.builder(version).id("every").url("http://example.org/TestScript/every").name("Every")
                .title("Everything").destinations(List.of(new Destination(1, "FHIR-Server"), new Destination(2, null)))
                .capabilities(List.of(new CapabilityRequirement(true, false, "needs read",
                        "http://example.org/CapabilityStatement/c", List.of("http://a", "http://b"), 1),
                        new CapabilityRequirement(false, true, null, null, List.of())))
                .fixtures(List.of(new FixtureDefinition("fx", true, true, "Patient/example"),
                        new FixtureDefinition("none", false, false, null)))
                .profiles(List.of(new ProfileDeclaration("p", "http://example.org/StructureDefinition/p")))
                .variables(List.of(new VariableDefinition("v", "dv", "Patient.id", null, null, "rs", "hint"),
                        new VariableDefinition("w", null, null, "/a", null, null, null),
                        new VariableDefinition("h", null, null, null, "ETag", "rs", null)))
                .setup(List.of(Operation.builder().type("update").resource("Patient").sourceId("fx").build()))
                .tests(List.of(new TestDefinition("t", "a test", actions), new TestDefinition("empty", null, List.of())))
                .teardown(List.of(Operation.builder().type("delete").resource("Patient").params("/1").build()))
                .build();
    }

    private static TestScript withAssertion(Assertion assertion) {
        return TestScript.builder(FhirVersion.R4).url("http://x").name("x")
                .tests(List.of(new TestDefinition("t", null, List.of(
                        Operation.builder().type("read").resource("Patient").params("/1").build(), assertion))))
                .build();
    }

    @Test
    void mapsTheAtCoreUpdateScript() throws IOException {
        TestScript ts = support.readTestScript(read(SampleData.testScript(SampleData.r4(),
                "TestScript-testscript-patient-update-at-core.json"))).testScript();

        assertThat(ts.id()).as("the logical id, without the resource type").isEqualTo("testscript-patient-update-at-core");
        assertThat(ts.name()).isEqualTo("TestScriptATCorePatientUpdate");
        assertThat(ts.fixtures()).singleElement().satisfies(f -> {
            assertThat(f.id()).isEqualTo("patient-update");
            assertThat(f.autocreate()).isFalse();
            assertThat(f.reference()).isEqualTo("Patient/HL7ATCorePatientUpdateTestExample");
        });
        // R4: TestScript.profile is a Reference carrying the id
        assertThat(ts.profiles()).singleElement().satisfies(p -> {
            assertThat(p.id()).isEqualTo("at-core-patient-profile");
            assertThat(p.canonical()).isEqualTo("https://fhir.hl7.at/core/r4/StructureDefinition/at-core-patient");
        });
        assertThat(ts.variables()).singleElement().satisfies(v -> {
            assertThat(v.name()).isEqualTo("patientResourceId");
            assertThat(v.defaultValue()).isEqualTo("HL7ATCorePatientUpdateTestExample");
        });
        Operation setupOperation = (Operation) ts.setup().getFirst();
        assertThat(setupOperation.type()).isEqualTo(OperationType.UPDATE);
        assertThat(setupOperation.params()).isEqualTo("/${patientResourceId}");
        assertThat(setupOperation.responseId()).isEqualTo("setup-response");
        Operation testOperation = (Operation) ts.tests().getFirst().actions().getFirst();
        assertThat(testOperation.requestHeaders()).singleElement()
                .satisfies(h -> assertThat(h.field() + ": " + h.value()).isEqualTo("Prefer: return=representation"));
        Assertion profileAssertion = (Assertion) ts.tests().getFirst().actions().get(2);
        assertThat(profileAssertion.check()).isEqualTo(new Check.ValidateProfile("at-core-patient-profile"));
        // R4 has no stopTestOnFail
        assertThat(profileAssertion.stopTestOnFail()).isFalse();
    }

    @Test
    void mapsEveryOperationTypeOfTheSampleScript() throws IOException {
        TestScript ts = support.readTestScript(read(SampleData.testScript(SampleData.samples(),
                "TestScript-testscript-all-operation-variants-with-assertions.json"))).testScript();

        List<OperationType> types = ts.tests().stream().flatMap(t -> t.actions().stream())
                .filter(Operation.class::isInstance).map(a -> ((Operation) a).type()).distinct().toList();
        assertThat(types).contains(OperationType.CREATE, OperationType.READ, OperationType.VREAD, OperationType.UPDATE,
                OperationType.PATCH, OperationType.SEARCH, OperationType.HISTORY, OperationType.CAPABILITIES,
                OperationType.DELETE, OperationType.BATCH, OperationType.TRANSACTION);
        assertThat(ts.tests().getFirst().actions()).filteredOn(Assertion.class::isInstance)
                .extracting(a -> ((Assertion) a).check())
                .contains(new Check.ResponseCode("201"), new Check.Response("created", 201));
    }

    @Test
    void mapsTheDestinationOfTheTestScriptAndOfItsOperations() throws IOException {
        TestScript ts = support.readTestScript(read(SampleData.testScript(SampleData.samples(),
                "TestScript-testscript-patient-update-at-core.json"))).testScript();

        assertThat(ts.destinations()).containsExactly(new Destination(1, "FHIR-Server"));
        assertThat(ts.tests().getFirst().actions()).filteredOn(Operation.class::isInstance)
                .extracting(a -> ((Operation) a).destination()).containsExactly(1, 1);
        assertThat(ts.capabilities()).isEmpty();
    }

    @Test
    void mapsMinimumIdAndNavigationLinks() throws IOException {
        TestScript ts = support.readTestScript(read(SampleData.testScript(SampleData.samples(),
                "TestScript-testscript-minimumId-navigationLinks.json"))).testScript();

        assertThat(ts.tests()).flatExtracting(t -> t.actions()).filteredOn(Assertion.class::isInstance)
                .extracting(a -> ((Assertion) a).check())
                .containsExactly(new Check.MinimumId("patient-create"), new Check.MinimumId("patient-create-xml"),
                        new Check.MinimumId("patient-create-xml"), new Check.NavigationLinks(false));
    }

    static TestReportContent report(String testScript) {
        return new TestReportContent("run-01", "run/01", "TS", testScript, "fail", new java.math.BigDecimal("50"),
                "tester", java.time.Instant.parse("2026-10-26T10:00:00Z"),
                List.of("http://localhost:8080/fhir", "http://localhost:8081/fhir"),
                List.of(new TestReportContent.Action(false, "pass", "create Patient (POST)", "communication/01_ts/REQ-0001_POST_Patient")),
                List.of(new TestReportContent.Test("t1", List.of(
                                new TestReportContent.Action(true, "warning", "responseCode '201': Assert failed", "REQ-0001"))),
                        new TestReportContent.Test("t2", List.of(
                                new TestReportContent.Action(true, "fail", "minimumId 'm': differences", "REQ-0002")))),
                List.of(new TestReportContent.Action(true, "error", "Autodelete failed", null)));
    }

    @Test
    void writesAValidR4TestReportWithTheTestScriptAsReference() {
        Body json = support.testReport(report("http://example.org/TestScript/ts"));

        org.hl7.fhir.r4.model.TestReport report = ca.uhn.fhir.context.FhirContext.forR4Cached().newJsonParser()
                .parseResource(org.hl7.fhir.r4.model.TestReport.class, json.text());
        assertThat(report.getIdPart()).isEqualTo("run-01");
        assertThat(report.getStatus()).isEqualTo(org.hl7.fhir.r4.model.TestReport.TestReportStatus.COMPLETED);
        assertThat(report.getTestScript().getReference()).isEqualTo("http://example.org/TestScript/ts");
        assertThat(report.getResult()).isEqualTo(org.hl7.fhir.r4.model.TestReport.TestReportResult.FAIL);
        assertThat(report.getScore().intValue()).isEqualTo(50);
        assertThat(report.getParticipant()).as("one participant per server").extracting(p -> p.getType().toCode() + " "
                + p.getUri()).containsExactly("server http://localhost:8080/fhir", "server http://localhost:8081/fhir");
        assertThat(report.getSetup().getActionFirstRep().getOperation().getDetail())
                .isEqualTo("communication/01_ts/REQ-0001_POST_Patient");
        assertThat(report.getTest()).extracting(t -> t.getActionFirstRep().getAssert().getResult().toCode())
                .containsExactly("warning", "fail");
        // the teardown has operations only
        assertThat(report.getTeardown().getActionFirstRep().getOperation().getResult().toCode()).isEqualTo("error");
    }

    @Test
    void rejectsAnR5TestScript() throws IOException {
        Body r5 = read(SampleData.testScript(SampleData.r5(), "TestScript-testscript-patient-create-at-core.json"));

        assertThat(support.check(r5).readable()).isFalse();
        assertThatThrownBy(() -> support.readTestScript(r5)).isInstanceOf(TestScriptFormatException.class)
                .hasMessageContaining("Not a valid FHIR R4 TestScript");
    }

    @Test
    void theR5SampleAmongTheSamplesIsNoR4TestScript() throws IOException {
        assertThat(support.check(read(SampleData.testScript(SampleData.samples(), R5_SAMPLE))).readable()).isFalse();
    }

    @Test
    void rejectsAnAssertWithTwoChecks() {
        Body twoChecks = Body.json("""
                {"resourceType":"TestScript","name":"x","status":"active","test":[{"action":[
                  {"assert":{"responseCode":"200","contentType":"json","warningOnly":false}}]}]}""");

        assertThatThrownBy(() -> support.readTestScript(twoChecks)).hasMessageContaining("exactly one");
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
    void fhirPathOnJsonAndXml() throws IOException {
        Body json = read(SampleData.r4().resolve("Example_Instances/Patient-HL7ATCorePatientCreateTestExample.json"));
        Body xml = Body.xml(Files.readString(SampleData.samples()
                .resolve("Example_Instances/Patient-HL7ATCorePatientCreateTestExampleXML.xml")));

        assertThat(support.fhirPath().evaluate(json, "Patient.id")).containsExactly("HL7ATCorePatientCreateTestExample");
        assertThat(support.fhirPath().evaluate(xml, "Patient.name.family")).containsExactly("Wolfesberger");
        assertThat(support.fhirPath().evaluate(xml, "Patient.name.given.count() = 2")).containsExactly(true);
    }

    @Test
    void fhirPathKeepsTheTypeOfDatesAndNumbersAsWritten() {
        Body observation = Body.json("""
                {"resourceType":"Observation","status":"final","code":{"text":"x"},
                 "effectiveDateTime":"2026-01-01T10:00:00+01:00","issued":"2026-01-01T09:00:00.000Z",
                 "valueQuantity":{"value":1.50},"meta":{"lastUpdated":"2026-01-01T09:00:00Z"}}""");
        Body patient = Body.json("{\"resourceType\":\"Patient\",\"birthDate\":\"1980-02\"}");

        assertThat(support.fhirPath().evaluate(observation, "Observation.effective")).singleElement()
                .isInstanceOf(FhirTemporal.class).hasToString("2026-01-01T10:00:00+01:00");
        assertThat(support.fhirPath().evaluate(observation, "Observation.issued")).singleElement()
                .isInstanceOf(FhirTemporal.class).hasToString("2026-01-01T09:00:00.000Z");
        assertThat(support.fhirPath().evaluate(patient, "Patient.birthDate")).singleElement()
                .isInstanceOf(FhirTemporal.class).hasToString("1980-02");
        assertThat(support.fhirPath().evaluate(observation, "Observation.value.value")).singleElement()
                .isEqualTo(new BigDecimal("1.50"));
        assertThat(support.fhirPath().evaluate(observation, "Observation.status")).containsExactly("final");
        // the text as written, for a TestScript that compares it as text (CHANGELOG)
        assertThat(support.fhirPath().evaluate(observation, "Observation.value.value.toString()")).containsExactly("1.50");
        assertThat(support.fhirPath().evaluate(observation, "Observation.effective.toString()"))
                .containsExactly("2026-01-01T10:00:00+01:00");
    }

    @Test
    void resourceTypeWorksAsInJsonBasedEngines() throws IOException {
        Body json = read(SampleData.r4().resolve("Example_Instances/Patient-HL7ATCorePatientCreateTestExample.json"));

        assertThat(support.fhirPath().evaluate(json, "Patient.resourceType = 'Patient'")).containsExactly(true);
        assertThat(support.fhirPath().evaluate(json, "Patient.resourceType")).containsExactly("Patient");
    }
}
