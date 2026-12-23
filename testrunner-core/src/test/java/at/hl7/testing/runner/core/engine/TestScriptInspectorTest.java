package at.hl7.testing.runner.core.engine;

import at.hl7.testing.runner.core.engine.TestScriptInspector.Inspection;
import at.hl7.testing.runner.core.engine.TestScriptInspector.Origin;
import at.hl7.testing.runner.core.config.RunConfiguration;
import at.hl7.testing.runner.core.model.Body;
import at.hl7.testing.runner.core.model.Check;
import at.hl7.testing.runner.core.model.TestScript;
import at.hl7.testing.runner.core.model.FhirVersion;
import at.hl7.testing.runner.core.model.VariableDefinition;
import at.hl7.testing.runner.core.spi.FhirVersionRegistry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import static at.hl7.testing.runner.core.engine.Scripts.check;
import static at.hl7.testing.runner.core.engine.Scripts.on;
import static at.hl7.testing.runner.core.engine.Scripts.op;
import static at.hl7.testing.runner.core.engine.Scripts.responseCode;
import static at.hl7.testing.runner.core.engine.Scripts.script;
import static at.hl7.testing.runner.core.engine.Scripts.test;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

/**
 * {@link TestScriptInspector} (ADR-0038): the checks of a run, without a run – all problems at once, fixtures resolved in
 * the folders given.
 */
class TestScriptInspectorTest {

    @TempDir
    Path examples;
    @TempDir
    Path drafts;

    private static TestScriptInspector inspector(String text, TestScript script) {
        return new TestScriptInspector(new FhirVersionRegistry(List.of(StubVersionSupport.of(Map.of(text, script)))));
    }

    private void write(Path folder, String name, String content) throws IOException {
        Files.writeString(folder.resolve(name), content);
    }

    @Test
    void findsTheFileOfEveryFixtureAndSaysWhatTheResourceIs() throws IOException {
        write(examples, "file-of-patient.json", EngineTestBase.PATIENT);
        var script = script().fixture("patient", true, true)
                .test(test("read", op("read", "Patient", null, "patient", null, null), responseCode("200"))).build();

        Inspection inspection = inspector("ts", script).inspect(Body.json("ts"), null, List.of(examples));

        assertThat(inspection.readable()).isTrue();
        assertThat(inspection.fhirVersion()).isEqualTo(FhirVersion.R4);
        assertThat(inspection.problems()).isEmpty();
        assertThat(inspection.fixtures()).singleElement().satisfies(fixture -> {
            assertThat(fixture.origin()).isEqualTo(Origin.EXAMPLE_INSTANCE);
            assertThat(fixture.file()).isEqualTo(examples.resolve("file-of-patient.json"));
            assertThat(fixture.resourceType()).isEqualTo("Patient");
            assertThat(fixture.resourceId()).isEqualTo("pat-1");
            assertThat(fixture.autocreate()).isTrue();
            assertThat(fixture.references()).containsExactly("Organization/org-1");
        });
    }

    @Test
    void aFolderInFrontWinsAndTheOthersAreStillConsulted() throws IOException {
        write(examples, "file-of-patient.json", EngineTestBase.PATIENT);
        write(examples, "file-of-organization.json", EngineTestBase.ORGANIZATION);
        write(drafts, "file-of-patient.json", "{\"resourceType\":\"Patient\",\"id\":\"from-the-draft\"}");
        var script = script().fixture("patient", false, false).fixture("organization", false, false)
                .test(test("t", op("create", "Patient", "patient", null, null, null),
                        op("create", "Organization", "organization", null, null, null))).build();

        Inspection inspection = inspector("ts", script).inspect(Body.json("ts"), null, List.of(drafts, examples));

        assertThat(inspection.fixtures()).extracting(TestScriptInspector.Fixture::resourceId)
                .containsExactly("from-the-draft", "org-1");
    }

    @Test
    void reportsEveryMissingFixtureWhereTheLoaderStopsAtTheFirst() {
        var script = script().fixture("patient", false, false).fixture("organization", false, false)
                .test(test("t", op("create", "Patient", "patient", null, null, null),
                        op("create", "Organization", "organization", null, null, null))).build();

        Inspection inspection = inspector("ts", script).inspect(Body.json("ts"), null, List.of(examples));

        assertThat(inspection.problems()).hasSize(2).allSatisfy(problem -> assertThat(problem)
                .startsWith("No Example Instance found for fixture").contains("Tried: "));
        assertThat(inspection.problems().getFirst()).contains("'patient'", "file-of-patient.json");
        assertThat(inspection.fixtures()).extracting(TestScriptInspector.Fixture::origin)
                .containsExactly(Origin.MISSING, Origin.MISSING);
        assertThat(inspection.fixtures().getFirst().tried()).contains(examples.resolve("file-of-patient.json"),
                examples.resolve("file-of-patient.xml"));
    }

    @Test
    void aMissingFixtureDoesNotCauseFollowUpMessages() {
        var script = script().fixture("patient", false, false)
                .test(test("t", op("create", "Patient", "patient", null, null, null), check(
                        new Check.MinimumId("patient")))).build();

        Inspection inspection = inspector("ts", script).inspect(Body.json("ts"), null, List.of(examples));

        assertThat(inspection.problems()).singleElement().asString().startsWith("No Example Instance found");
    }

    @Test
    void appliesTheChecksOfARunAndNamesThePlace() {
        var script = script().test(test("t", op("read", null, null, "nope", null, null))).build();

        Inspection inspection = inspector("ts", script).inspect(Body.json("ts"), null, List.of(examples));

        assertThat(inspection.problems()).singleElement().asString()
                .contains("Test 't', action 1: targetId 'nope' is neither a fixture");
    }

    @Test
    void warnsAboutWhatARunWarnsAboutBeforeSending() throws IOException {
        write(examples, "file-of-patient.json", EngineTestBase.PATIENT);
        write(examples, "file-of-organization.json", EngineTestBase.ORGANIZATION);
        var script = script().fixture("patient", false, false).fixture("organization", false, false)
                .test(test("t", op("create", "Patient", "patient", null, null, null),
                        op("create", "Organization", "organization", null, null, null),
                        check(new Check.RequestMethod("POST")))).build();

        Inspection inspection = inspector("ts", script).inspect(Body.json("ts"), null, List.of(examples));

        assertThat(inspection.problems()).isEmpty();
        assertThat(inspection.warnings()).satisfiesExactly(
                unsupported -> assertThat(unsupported).startsWith("Test 't', action 3: requestMethod is not supported"),
                order -> assertThat(order).contains("sends fixture 'patient'", "fixture 'organization' is only created"));
    }

    @Test
    void listsWhereAFixtureIsUsedInTheElementsThatNameIt() throws IOException {
        write(examples, "file-of-patient.json", EngineTestBase.PATIENT);
        var script = script().fixture("patient", true, false)
                .variable(new VariableDefinition("pid", null, "id", null, null, "patient", null))
                .test(test("t", op("create", "Patient", "patient", null, null, "created"),
                        on(check(new Check.MinimumId("patient")), "created")))
                .build();

        Inspection inspection = inspector("ts", script).inspect(Body.json("ts"), null, List.of(examples));

        assertThat(inspection.usesOf("patient")).extracting(TestScriptInspector.Use::where,
                TestScriptInspector.Use::element).containsExactly(
                tuple("Variable 'pid'", "sourceId"),
                tuple("Test 't', action 1", "sourceId"),
                tuple("Test 't', action 2", "minimumId"));
        assertThat(inspection.usesOf("created")).extracting(TestScriptInspector.Use::element)
                .containsExactly("sourceId");
    }

    @Test
    void showsWhatThisRunnerDoesBeyondTheSpecification() throws IOException {
        write(examples, "file-of-patient.json",
                "{\"resourceType\":\"Patient\",\"id\":\"${pid}\",\"managingOrganization\":{\"reference\":\"Organization/o1\"}}");
        var script = script().fixture("patient", false, false)
                .variable(new VariableDefinition("pid", "p1", null, null, null, null, null))
                .test(test("t", op("create", "Patient", "patient", null, null, null))).build();

        Inspection inspection = inspector("ts", script).inspect(Body.json("ts"), null, List.of(examples));

        assertThat(inspection.fixtures().getFirst().placeholders()).containsExactly("pid");
        assertThat(inspection.fixtures().getFirst().references()).containsExactly("Organization/o1");
    }

    @Test
    void aTextThatIsNoTestScriptIsUnreadableWithTheReason() {
        Inspection inspection = inspector("ts", script().build()).inspect(Body.json("not a script"), null, List.of());

        assertThat(inspection.readable()).isFalse();
        assertThat(inspection.testScript()).isNull();
        assertThat(inspection.problems()).singleElement().asString()
                .startsWith("The FHIR version could not be determined").contains("R4: unknown script");
    }

    @Test
    void aPinnedVersionWithoutAModuleIsSaid() {
        Inspection inspection = inspector("ts", script().build()).inspect(Body.json("ts"), FhirVersion.R5, List.of());

        assertThat(inspection.problems()).singleElement().asString().contains("No module supports FHIR R5");
    }

    @Test
    void theBuiltInValuesAreTheOnesARunProvides() {
        Instant now = Instant.parse("2026-12-23T10:00:00Z");
        RunContext run = RunContext.start(new RunConfiguration(null, null, null, null, null, null, null, null), now,
                "run");

        assertThat(ExecutionFactory.builtInNames()).isEqualTo(ExecutionFactory.builtInValues(run, 1, now).keySet());
    }
}
