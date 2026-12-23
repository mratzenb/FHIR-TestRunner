package at.hl7.testing.runner.core.engine;

import at.hl7.testing.runner.core.engine.AssertionPreview.Subject;
import at.hl7.testing.runner.core.engine.AssertionPreview.Verdict;
import at.hl7.testing.runner.core.http.Exchange;
import at.hl7.testing.runner.core.http.FhirRequest;
import at.hl7.testing.runner.core.http.FhirResponse;
import at.hl7.testing.runner.core.http.HttpHeaders;
import at.hl7.testing.runner.core.model.Action;
import at.hl7.testing.runner.core.model.Assertion;
import at.hl7.testing.runner.core.model.Check;
import at.hl7.testing.runner.core.model.FhirVersion;
import at.hl7.testing.runner.core.model.HttpMethod;
import at.hl7.testing.runner.core.model.Operator;
import at.hl7.testing.runner.core.report.ActionResult;
import at.hl7.testing.runner.core.report.Outcome;
import at.hl7.testing.runner.core.report.TestScriptResult;
import at.hl7.testing.runner.testsupport.InMemoryFhirServer.Answer;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static at.hl7.testing.runner.core.engine.Scripts.op;
import static at.hl7.testing.runner.core.engine.Scripts.script;
import static at.hl7.testing.runner.core.engine.Scripts.test;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * The preview and a run decide alike: the same assertions on the same response, once in a TestScript run by the real
 * {@link TestRunner} against a server and once through {@link AssertionPreview}, give the same outcome and the same
 * reason.
 */
class AssertionPreviewMatchesRunTest extends EngineTestBase {

    static final String BODY = """
            {"resourceType":"Patient","id":"pat-1","birthDate":"2026-01","name":[{"family":"Bucher"},{"family":"Mayer"}]}""";

    @Test
    void everyAssertionHasTheSameOutcomeAndReasonInARunAndInThePreview() {
        server.on("GET", "/Patient/pat-1", Answer.json(200, BODY));
        List<Assertion> assertions = List.of(
                a(new Check.ResponseCode("200"), Operator.EQUALS, null),
                a(new Check.ResponseCode("201"), Operator.EQUALS, null),
                a(new Check.Resource("Patient"), Operator.EQUALS, null),
                a(new Check.Resource("Organization"), Operator.EQUALS, null),
                a(new Check.Expression("Patient.id"), Operator.EQUALS, "pat-1"),
                a(new Check.Expression("Patient.name.family"), Operator.EQUALS, "Bucher"),
                a(new Check.Expression("Patient.birthDate"), Operator.GREATER_THAN, "2025-12-31"),
                a(new Check.Expression("Patient.gender"), Operator.NOT_EMPTY, null),
                a(new Check.Path("$.id"), Operator.EQUALS, "pat-2"),
                a(new Check.Path("$.name[*].family"), Operator.EQUALS, "Bucher"),
                a(new Check.Path("$.name[*].family"), Operator.EMPTY, null),
                a(new Check.HeaderField("Content-Type"), Operator.CONTAINS, "xml"),
                a(new Check.ResponseCode("201"), Operator.EQUALS, null).toBuilder().warningOnly(true).build(),
                a(new Check.RequestUrl("x"), Operator.EQUALS, "x"));
        List<Action> actions = new ArrayList<>(List.of(op("read", "Patient", null, null, "/pat-1", null)));
        actions.addAll(assertions);
        harness.add("ts", script().test(test("t", actions.toArray(Action[]::new))).build());

        TestScriptResult run = harness.runOne();

        List<ActionResult> results = run.phases().stream().filter(p -> p.name().equals("t")).findFirst().orElseThrow()
                .actions().stream().filter(r -> r.kind().equals(ActionResult.ASSERT)).toList();
        assertThat(results).hasSameSizeAs(assertions);
        Exchange exchange = new Exchange("REQ-0001", new FhirRequest(HttpMethod.GET,
                URI.create(server.baseUrl() + "/Patient/pat-1"), HttpHeaders.empty(), null),
                FhirResponse.text(200, "OK", "HTTP/1.1", HttpHeaders.of(Map.of("Content-Type",
                        List.of("application/fhir+json;charset=UTF-8"))), BODY), Duration.ZERO);
        AssertionPreview preview = AssertionPreview.of(FhirVersion.R4, new StubFhirPath());
        for (int i = 0; i < assertions.size(); i++) {
            Verdict verdict = preview.preview(assertions.get(i), Subject.of(exchange));
            ActionResult result = results.get(i);
            assertThat(verdict.description()).as("action %d", i + 1).isEqualTo(result.description());
            assertThat(verdict.outcome()).as(result.description()).isEqualTo(result.outcome());
            assertThat(verdict.warning()).as(result.description()).isEqualTo(result.warning());
            if (verdict.message() != null) {
                assertThat(result.message()).as(result.description()).endsWith(verdict.message());
            } else {
                assertThat(result.message()).isNull();
            }
        }
        assertThat(results).extracting(ActionResult::outcome).contains(Outcome.PASS, Outcome.FAIL, Outcome.ERROR);
    }

    private static Assertion a(Check check, Operator operator, String value) {
        return Assertion.builder(check).operator(operator).value(value).build();
    }
}
