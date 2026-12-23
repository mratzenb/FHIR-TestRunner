package at.hl7.testing.runner.workbench.explore;

import at.hl7.testing.runner.testsupport.InMemoryFhirServer;
import at.hl7.testing.runner.testsupport.InMemoryFhirServer.Answer;
import at.hl7.testing.runner.workbench.WorkbenchFixture;
import at.hl7.testing.runner.workbench.common.WorkbenchException;
import at.hl7.testing.runner.workbench.workspace.OAuth2Profile;
import at.hl7.testing.runner.workbench.workspace.ServerProfile;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Exploring a server (ADR-0028): a request through the runner's own client, an expression on the response, an assertion
 * previewed – with the rules of ADR-0031 about where a request may go and what is written and shown.
 */
class ExplorerTest {

    static final String PATIENT = """
            {"resourceType":"Patient","id":"1","name":[{"family":"Muster","given":["Andreas","Max"]}],
             "birthDate":"1990-12-24","deceasedBoolean":false}""";
    static final String PATIENT_XML = "<Patient xmlns=\"http://hl7.org/fhir\"><id value=\"1\"/>"
            + "<name><family value=\"Muster\"/></name></Patient>";

    @TempDir
    Path workspace;
    @TempDir
    Path cache;
    WorkbenchFixture fixture;
    InMemoryFhirServer server;
    Explorer explorer;

    @BeforeEach
    void start() {
        fixture = new WorkbenchFixture(workspace, cache);
        server = InMemoryFhirServer.start("4.0.1");
        server.on("GET", "/Patient/1", Answer.json(200, PATIENT));
        server.on("GET", "/Patient/1.xml", new Answer(200, PATIENT_XML, Map.of("Content-Type", "application/fhir+xml")));
        explorer = fixture.workbench.explorer();
        fixture.workbench.servers().create(new ServerProfile("local", "Local", server.baseUrl(), Map.of(), null, "R4",
                null, null));
    }

    @AfterEach
    void stop() {
        server.close();
        fixture.close();
    }

    static ExploreRequest get(String path) {
        return new ExploreRequest("local", "GET", path, null, null, null);
    }

    // ---- sending

    @Test
    void aRequestGoesThroughTheRunnersClientAndTheExchangeIsShown() {
        ExchangeView exchange = explorer.send(get("Patient/1"));

        assertThat(exchange.id()).isEqualTo("REQ-0001");
        assertThat(exchange.serverId()).isEqualTo("local");
        assertThat(exchange.method()).isEqualTo("GET");
        assertThat(exchange.url()).isEqualTo(server.baseUrl() + "/Patient/1");
        assertThat(exchange.response().status()).isEqualTo(200);
        assertThat(exchange.response().body().format()).isEqualTo("json");
        assertThat(exchange.response().body().content()).contains("Muster");
        assertThat(exchange.request().headers()).extracting(HeaderView::name, HeaderView::value)
                .contains(org.assertj.core.groups.Tuple.tuple("Accept", "application/fhir+json"));
        assertThat(explorer.exchange("REQ-0001")).isEqualTo(exchange);
    }

    @Test
    void everythingSentIsOnDiskAfterwardsAsInARunsCommunicationLog() {
        explorer.send(get("Patient/1"));

        RawExchange raw = explorer.raw("REQ-0001");

        assertThat(raw.request()).startsWith("GET " + server.baseUrl() + "/Patient/1 HTTP/1.1");
        assertThat(raw.response()).contains("200").contains("Muster");
        assertThat(raw.error()).isEmpty();
        try (Stream<Path> files = Files.walk(workspace.resolve(".workbench/explore"))) {
            assertThat(files.map(Path::toString)).anyMatch(f -> f.endsWith("communication/explore/"
                    + "REQ-0001_GET_Patient_1/request.http"));
        } catch (IOException e) {
            throw new AssertionError(e);
        }
    }

    @Test
    void requestIdsCountUpWithinTheSession() {
        explorer.send(get("Patient/1"));

        assertThat(explorer.send(get("Patient/1")).id()).isEqualTo("REQ-0002");
    }

    @Test
    void aPostBodyGetsAContentTypeFromItsContentAndAGetCannotHaveABody() {
        ExchangeView json = explorer.send(new ExploreRequest("local", "post", "Patient", null,
                "{\"resourceType\":\"Patient\"}", null));
        ExchangeView xml = explorer.send(new ExploreRequest("local", "POST", "Patient", null,
                "<Patient xmlns=\"http://hl7.org/fhir\"/>", null));

        assertThat(json.request().headers()).extracting(HeaderView::name, HeaderView::value)
                .contains(org.assertj.core.groups.Tuple.tuple("Content-Type", "application/fhir+json"));
        assertThat(xml.request().headers()).extracting(HeaderView::value).contains("application/fhir+xml");
        assertThat(json.request().body().content()).isEqualTo("{\"resourceType\":\"Patient\"}");
        assertThatThrownBy(() -> explorer.send(new ExploreRequest("local", "GET", "Patient", null, "{}", null)))
                .isInstanceOf(WorkbenchException.class).hasMessageContaining("A GET request has no body");
    }

    @Test
    void theAcceptOfARequestWinsOverTheDefault() {
        ExchangeView exchange = explorer.send(new ExploreRequest("local", "GET", "Patient/1.xml", null, null,
                "application/fhir+xml"));

        assertThat(exchange.request().headers()).extracting(HeaderView::value).contains("application/fhir+xml");
        assertThat(exchange.response().body().format()).isEqualTo("xml");
    }

    @Test
    void aServerThatIsNotConfiguredIsNotFoundAndAMethodThatDoesNotExistIsRefused() {
        assertThatThrownBy(() -> explorer.send(new ExploreRequest("nope", "GET", "x", null, null, null)))
                .isInstanceOfSatisfying(WorkbenchException.class, e -> assertThat(e.kind())
                        .isEqualTo(WorkbenchException.Kind.NOT_FOUND));
        assertThatThrownBy(() -> explorer.send(new ExploreRequest("local", "FETCH", "x", null, null, null)))
                .isInstanceOf(WorkbenchException.class).hasMessageContaining("Unknown HTTP method");
        assertThat(server.requests()).isEmpty();
    }

    @Test
    void aRequestOutsideTheServerIsRefusedBeforeAnythingIsSent() {
        for (String path : new String[]{"http://evil.example.org/Patient", "//evil.example.org/x", "../admin",
                "Patient/../../admin", "Patient/%2e%2e/x", server.baseUrl().replace("127.0.0.1", "localhost") + "x"}) {
            assertThatThrownBy(() -> explorer.send(get(path))).as(path).isInstanceOfSatisfying(WorkbenchException.class,
                    e -> assertThat(e.kind()).isEqualTo(WorkbenchException.Kind.REQUEST_OUTSIDE_SERVER));
        }
        assertThat(server.requests()).isEmpty();
    }

    @Test
    void aLinkBelowTheBaseOfTheServerIsFollowedAsAPath() {
        ExchangeView exchange = explorer.send(get(server.baseUrl() + "/Patient/1"));

        assertThat(exchange.url()).isEqualTo(server.baseUrl() + "/Patient/1");
        assertThat(explorer.send(get("/Patient/1?_pretty=true")).url()).endsWith("/Patient/1?_pretty=true");
    }

    @Test
    void aPathWithASpaceOrABackslashIsNotAUri() {
        assertThatThrownBy(() -> explorer.send(get("Patient?name=Max Muster"))).isInstanceOf(WorkbenchException.class)
                .hasMessageContaining("percent-encoded");
        assertThatThrownBy(() -> explorer.send(get("Patient\\1"))).isInstanceOf(WorkbenchException.class);
    }

    @Test
    void aRedirectIsShownAsItIsAndNotFollowed() {
        server.on("GET", "/Patient/old", new Answer(302, "", Map.of("Location", "http://127.0.0.1:1/elsewhere")));

        ExchangeView exchange = explorer.send(get("Patient/old"));

        assertThat(exchange.response().status()).isEqualTo(302);
        assertThat(exchange.response().headers()).extracting(HeaderView::name, HeaderView::value)
                .contains(org.assertj.core.groups.Tuple.tuple("location", "http://127.0.0.1:1/elsewhere"));
        assertThat(server.requestLines()).containsExactly("GET /Patient/old");
    }

    @Test
    void aServerThatGivesNoResponseIsUnreachableAndTheRequestIsStillOnDisk() {
        fixture.workbench.servers().create(new ServerProfile("gone", "Gone", "http://127.0.0.1:1/fhir", Map.of(), null,
                null, null, null));

        assertThatThrownBy(() -> explorer.send(new ExploreRequest("gone", "GET", "Patient/1", null, null, null)))
                .isInstanceOfSatisfying(WorkbenchException.class, e -> {
                    assertThat(e.kind()).isEqualTo(WorkbenchException.Kind.SERVER_UNREACHABLE);
                    assertThat(e.requestId()).contains("REQ-0001");
                });
        assertThat(explorer.raw("REQ-0001").request()).startsWith("GET http://127.0.0.1:1/fhir/Patient/1");
        assertThat(explorer.raw("REQ-0001").error()).contains("No response received");
    }

    // ---- credentials

    @Test
    void aReferenceInAHeaderIsResolvedWhenSentAndTheValueNeverShownOrWritten() throws IOException {
        fixture.environment.put("FHIR_TOKEN", "s3cr3t-token-value");
        fixture.workbench.servers().create(new ServerProfile("secured", "Secured", server.baseUrl(),
                Map.of("Authorization", "Bearer ${FHIR_TOKEN}"), null, null, null, null));

        ExchangeView exchange = explorer.send(new ExploreRequest("secured", "GET", "Patient/1", null, null, null));

        assertThat(server.requests().getFirst().header("Authorization")).as("sent for real")
                .isEqualTo("Bearer s3cr3t-token-value");
        assertThat(exchange.request().headers()).extracting(HeaderView::name, HeaderView::value)
                .contains(org.assertj.core.groups.Tuple.tuple("Authorization", "Bearer ***"));
        assertThat(explorer.raw(exchange.id()).request()).contains("Authorization: Bearer ***")
                .doesNotContain("s3cr3t-token-value");
        try (Stream<Path> files = Files.walk(workspace)) {
            for (Path file : files.filter(Files::isRegularFile).toList()) {
                assertThat(Files.readString(file)).as(file.toString()).doesNotContain("s3cr3t-token-value");
            }
        }
    }

    @Test
    void aRequestThatSetsAnAuthorizationHeaderItselfIsMaskedToo() {
        ExchangeView exchange = explorer.send(new ExploreRequest("local", "GET", "Patient/1",
                Map.of("Authorization", "Basic dXNlcjpwYXNz"), null, null));

        assertThat(exchange.request().headers()).extracting(HeaderView::value).contains("Basic ***")
                .doesNotContain("Basic dXNlcjpwYXNz");
        assertThat(explorer.raw(exchange.id()).request()).doesNotContain("dXNlcjpwYXNz");
    }

    @Test
    void anEnvironmentVariableThatIsNotSetKeepsTheRequestFromBeingSent() {
        fixture.workbench.servers().create(new ServerProfile("secured", "Secured", server.baseUrl(),
                Map.of("Authorization", "Bearer ${NOT_SET_ANYWHERE}"), null, null, null, null));

        assertThatThrownBy(() -> explorer.send(new ExploreRequest("secured", "GET", "Patient/1", null, null, null)))
                .isInstanceOfSatisfying(WorkbenchException.class, e -> assertThat(e.getMessage())
                        .contains("NOT_SET_ANYWHERE is not set").contains("'secured'"));
        assertThat(server.requests()).isEmpty();
    }

    @Test
    void anOAuth2TokenIsFetchedOnceAndSentAsABearerTokenThatIsMasked() {
        server.on("POST", "/token", Answer.json(200, "{\"access_token\":\"tok-123\",\"token_type\":\"Bearer\","
                + "\"expires_in\":3600}"));
        fixture.environment.put("CLIENT_SECRET", "client-secret-value");
        fixture.workbench.servers().create(new ServerProfile("oauth", "OAuth", server.baseUrl(), Map.of(),
                new OAuth2Profile(server.baseUrl() + "/token", "client", "${CLIENT_SECRET}", "system/*.rs", null),
                null, null, null));

        ExchangeView first = explorer.send(new ExploreRequest("oauth", "GET", "Patient/1", null, null, null));
        explorer.send(new ExploreRequest("oauth", "GET", "Patient/1", null, null, null));

        assertThat(server.requestLines()).containsExactly("POST /token", "GET /Patient/1", "GET /Patient/1");
        assertThat(server.requests().get(1).header("Authorization")).isEqualTo("Bearer tok-123");
        assertThat(server.requests().getFirst().body()).contains("grant_type=client_credentials");
        assertThat(first.request().headers()).extracting(HeaderView::value).contains("Bearer ***");
        assertThat(explorer.raw(first.id()).request()).doesNotContain("tok-123");
    }

    // ---- evaluation

    @Test
    void fhirPathIsEvaluatedOnTheResponseWithTheTypesOfTheValues() {
        ExchangeView exchange = explorer.send(get("Patient/1"));

        EvaluationView names = explorer.evaluate(new EvaluationRequest(exchange.id(), null, null, null, "fhirpath",
                "Patient.name.given", null));
        EvaluationView birth = explorer.evaluate(new EvaluationRequest(exchange.id(), "response", null, null,
                "FHIRPath", "Patient.birthDate", null));
        EvaluationView deceased = explorer.evaluate(new EvaluationRequest(exchange.id(), null, null, null, "fhirpath",
                "Patient.deceased", null));

        assertThat(names.version()).as("the version of the exchange's server").isEqualTo("R4");
        assertThat(names.values()).extracting(ValueView::type, ValueView::text)
                .containsExactly(org.assertj.core.groups.Tuple.tuple("string", "Andreas"),
                        org.assertj.core.groups.Tuple.tuple("string", "Max"));
        assertThat(names.totalCount()).isEqualTo(2);
        assertThat(names.notes()).extracting(NoteView::id).as("several values: an equals assertion would fail")
                .containsExactly("several-values");
        assertThat(birth.values()).extracting(ValueView::type, ValueView::text)
                .containsExactly(org.assertj.core.groups.Tuple.tuple("date", "1990-12-24"));
        assertThat(deceased.values()).extracting(ValueView::type, ValueView::text)
                .containsExactly(org.assertj.core.groups.Tuple.tuple("boolean", "false"));
    }

    @Test
    void anExpressionThatTheEngineRejectsIsTheResultWithTheReasonAndANoteNotAnError() {
        ExchangeView exchange = explorer.send(get("Patient/1"));

        EvaluationView ofType = explorer.evaluate(new EvaluationRequest(exchange.id(), null, null, null, "fhirpath",
                "Patient.deceased.ofType(boolean)", null));

        assertThat(ofType.error()).contains("cannot be evaluated").containsIgnoringCase("ofType");
        assertThat(ofType.values()).isEmpty();
        assertThat(ofType.notes()).extracting(NoteView::id).containsExactly("fhirpath-oftype");
        assertThat(ofType.notes().getFirst().pinnedBy()).contains("FhirPathOnResourcesIT");
    }

    @Test
    void jsonPathAndXPathFollowTheFormatOfTheBodyAndSayWhenTheyDoNot() {
        ExchangeView json = explorer.send(get("Patient/1"));
        ExchangeView xml = explorer.send(get("Patient/1.xml"));

        EvaluationView jsonPath = explorer.evaluate(new EvaluationRequest(json.id(), null, null, null, "jsonpath",
                "$.name[0].family", null));
        EvaluationView xPath = explorer.evaluate(new EvaluationRequest(xml.id(), null, null, null, "xpath",
                "Patient/name/family/@value", null));
        EvaluationView wrong = explorer.evaluate(new EvaluationRequest(xml.id(), null, null, null, "jsonpath",
                "$.name", null));
        EvaluationView function = explorer.evaluate(new EvaluationRequest(json.id(), null, null, null, "jsonpath",
                "$.name.length()", null));

        assertThat(jsonPath.values()).extracting(ValueView::type, ValueView::text)
                .containsExactly(org.assertj.core.groups.Tuple.tuple("text", "Muster"));
        assertThat(xPath.values()).extracting(ValueView::text).containsExactly("Muster");
        assertThat(wrong.error()).contains("can only be evaluated on JSON");
        assertThat(function.values()).isEmpty();
        assertThat(function.notes()).extracting(NoteView::id).containsExactly("jsonpath-functions");
    }

    @Test
    void aBodyThatIsGivenCanBeEvaluatedWithoutAnExchangeAndTheVersionDecidesTheEngine() {
        EvaluationView r5 = explorer.evaluate(new EvaluationRequest(null, null,
                "{\"resourceType\":\"Patient\",\"text\":{\"status\":\"generated\","
                        + "\"div\":\"<div xmlns=\\\"http://www.w3.org/1999/xhtml\\\">Generated Narrative</div>\"}}",
                "application/fhir+json", "fhirpath", "Patient.text.div", "R5"));

        assertThat(r5.version()).isEqualTo("R5");
        assertThat(r5.notes()).extracting(NoteView::id).containsExactly("fhirpath-text-div-r5");
    }

    @Test
    void theRequestsOwnBodyCanBeEvaluatedAndAMissingOneSaysSo() {
        ExchangeView exchange = explorer.send(new ExploreRequest("local", "POST", "Patient", null, PATIENT, null));
        ExchangeView get = explorer.send(get("Patient/1"));

        EvaluationView sent = explorer.evaluate(new EvaluationRequest(exchange.id(), "request", null, null, "fhirpath",
                "Patient.id", null));
        EvaluationView none = explorer.evaluate(new EvaluationRequest(get.id(), "request", null, null, "fhirpath",
                "Patient.id", null));

        assertThat(sent.values()).extracting(ValueView::text).containsExactly("1");
        assertThat(none.error()).contains("The body is empty");
    }

    @Test
    void anEvaluationIsBoundedInValuesAndSaysItWasCut() {
        try (WorkbenchFixture small = new WorkbenchFixture(workspace.resolve("small"), cache.resolve("small"),
                new EvaluationLimits(null, 0, 1, 0, 0))) {
            small.workbench.servers().create(new ServerProfile("local", "Local", server.baseUrl(), Map.of(), null, null,
                    null, null));
            ExchangeView exchange = small.workbench.explorer().send(get("Patient/1"));

            EvaluationView view = small.workbench.explorer().evaluate(new EvaluationRequest(exchange.id(), null, null,
                    null, "fhirpath", "Patient.name.given", null));

            assertThat(view.values()).hasSize(1);
            assertThat(view.totalCount()).isEqualTo(2);
            assertThat(view.truncated()).isTrue();
        }
    }

    @Test
    void aBodyIsShownCutAtALimitAndNeverAsMarkup() {
        try (WorkbenchFixture small = new WorkbenchFixture(workspace.resolve("small"), cache.resolve("small"),
                new EvaluationLimits(null, 0, 0, 0, 20))) {
            small.workbench.servers().create(new ServerProfile("local", "Local", server.baseUrl(), Map.of(), null, null,
                    null, null));

            BodyView body = small.workbench.explorer().send(get("Patient/1")).response().body();

            assertThat(body.content()).hasSize(20);
            assertThat(body.truncated()).isTrue();
            assertThat(body.length()).isGreaterThan(20);
        }
    }

    @Test
    void aRequestForAnEvaluationNeedsAKnownKindAnExpressionAndABody() {
        ExchangeView exchange = explorer.send(get("Patient/1"));

        assertThatThrownBy(() -> explorer.evaluate(new EvaluationRequest(exchange.id(), null, null, null, "regex", "x",
                null))).isInstanceOf(WorkbenchException.class).hasMessageContaining("fhirpath, jsonpath or xpath");
        assertThatThrownBy(() -> explorer.evaluate(new EvaluationRequest(exchange.id(), null, null, null, "fhirpath", " ",
                null))).hasMessageContaining("expression is required");
        assertThatThrownBy(() -> explorer.evaluate(new EvaluationRequest(null, null, null, null, "fhirpath", "x", null)))
                .hasMessageContaining("Give an exchange or a body");
        assertThatThrownBy(() -> explorer.evaluate(new EvaluationRequest("REQ-9999", null, null, null, "fhirpath", "x",
                null))).isInstanceOfSatisfying(WorkbenchException.class, e -> assertThat(e.kind())
                .isEqualTo(WorkbenchException.Kind.NOT_FOUND));
        assertThatThrownBy(() -> explorer.evaluate(new EvaluationRequest(exchange.id(), null, null, null, "fhirpath", "x",
                "R9"))).isInstanceOf(WorkbenchException.class);
        assertThatThrownBy(() -> explorer.evaluate(new EvaluationRequest(exchange.id(), null, null, null, "fhirpath", "x",
                "R6"))).hasMessageContaining("no module for FHIR R6");
    }

    // ---- assertion preview

    private PreviewView preview(String exchangeId, String assertion, String version) {
        return explorer.preview(new PreviewRequest(exchangeId, assertion, version));
    }

    @Test
    void anAssertionThatHoldsPassesAndOneThatDoesNotFailsWithTheEnginesMessage() {
        ExchangeView exchange = explorer.send(get("Patient/1"));

        PreviewView okay = preview(exchange.id(), "{\"description\":\"ok\",\"response\":\"okay\",\"warningOnly\":false}",
                null);
        PreviewView wrong = preview(exchange.id(), "{\"responseCode\":\"404\",\"warningOnly\":false}", null);
        PreviewView value = preview(exchange.id(), """
                {"expression":"Patient.name.family","operator":"equals","value":"Muster","warningOnly":false}""", null);
        PreviewView mismatch = preview(exchange.id(), """
                {"expression":"Patient.name.family","operator":"equals","value":"Mustermann","warningOnly":false}""",
                null);

        assertThat(okay.outcome()).isEqualTo("pass");
        assertThat(okay.requestId()).isEqualTo("REQ-0001");
        assertThat(okay.version()).isEqualTo("R4");
        assertThat(wrong.outcome()).isEqualTo("fail");
        assertThat(wrong.message()).contains("404").contains("200");
        assertThat(value.outcome()).isEqualTo("pass");
        assertThat(mismatch.outcome()).isEqualTo("fail");
        assertThat(mismatch.message()).contains("Mustermann").contains("Muster");
    }

    @Test
    void aFailureThatIsOnlyAWarningPassesWithTheWarning() {
        ExchangeView exchange = explorer.send(get("Patient/1"));

        PreviewView view = preview(exchange.id(), "{\"responseCode\":\"404\",\"warningOnly\":true}", null);

        assertThat(view.outcome()).isEqualTo("pass");
        assertThat(view.warning()).isTrue();
        assertThat(view.message()).contains("404");
    }

    @Test
    void anAssertionThatCannotBeEvaluatedIsAnErrorWithTheReason() {
        ExchangeView exchange = explorer.send(get("Patient/1"));

        PreviewView ofType = preview(exchange.id(), """
                {"expression":"Patient.deceased.ofType(boolean)","operator":"equals","value":"false",
                 "warningOnly":false}""", null);

        assertThat(ofType.outcome()).isEqualTo("error");
        assertThat(ofType.message()).containsIgnoringCase("ofType");
    }

    @Test
    void anAssertionThatUsesAVariableSaysAPreviewCannotResolveIt() {
        ExchangeView exchange = explorer.send(get("Patient/1"));

        PreviewView view = preview(exchange.id(), """
                {"expression":"Patient.id","operator":"equals","value":"${patientId}","warningOnly":false}""", null);

        assertThat(view.outcome()).isEqualTo("error");
        assertThat(view.message()).contains("${patientId}").contains("comes from a run");
    }

    @Test
    void theAssertionIsReadInTheVersionOfTheTestScriptItIsFor() {
        ExchangeView exchange = explorer.send(get("Patient/1"));

        PreviewView r5 = preview(exchange.id(), """
                {"expression":"Patient.name.family","operator":"equals","value":"Muster","warningOnly":false,
                 "stopTestOnFail":false}""", "R5");

        assertThat(r5.version()).isEqualTo("R5");
        assertThat(r5.outcome()).isEqualTo("pass");
    }

    @Test
    void anAssertionTheVersionsReaderRejectsOrThatIsNoJsonIsRefusedWithTheReason() {
        ExchangeView exchange = explorer.send(get("Patient/1"));

        assertThatThrownBy(() -> preview(exchange.id(), "{\"response\":\"nonsense\"}", null))
                .isInstanceOfSatisfying(WorkbenchException.class, e -> {
                    assertThat(e.kind()).isEqualTo(WorkbenchException.Kind.VALIDATION);
                    assertThat(e.getMessage()).contains("not valid in FHIR R4");
                });
        assertThatThrownBy(() -> preview(exchange.id(), "{not json", null)).hasMessageContaining("no valid JSON");
        assertThatThrownBy(() -> preview(exchange.id(), "[1]", null)).hasMessageContaining("must be a JSON object");
        assertThatThrownBy(() -> preview("REQ-9999", "{}", null)).isInstanceOfSatisfying(WorkbenchException.class,
                e -> assertThat(e.kind()).isEqualTo(WorkbenchException.Kind.NOT_FOUND));
    }
}
