---
name: testrunner-testing
description: How tests are written in the FHIR TestScript Runner (TestRunnerOnJava) – test levels, which test class covers what, the shared test doubles of testrunner-test-support (InMemoryFhirServer, FakeValidatorJar/FakeValidator, FakePackageServer, SampleData) and the core Harness/Scripts builders, the test data folders, and conventions. Use when writing, fixing or locating tests, adding a test double, or changing testdata/.
---

# Testing (ADR-0009)

Read when the task needs it: [which class covers what, test data](references/test-classes.md) ·
[engine tests: `Harness` and `Scripts`](references/engine-tests.md) · [shared test doubles](references/test-doubles.md) ·
[workbench and browser tests](references/workbench-tests.md) · [server lab](references/server-lab.md).
Commands: skill `testrunner-build-and-run`.

No FHIR server and no real validator needed: `mvn verify` runs the tests against doubles in a few minutes.

## Where a new test belongs

| What changes | Test |
|---|---|
| Engine behaviour | the class of its concern in `core/engine/`, extending `EngineTestBase` (`OperationsTest`, `AssertionsTest`, `FixturesTest`, `ChecksBeforeSendingTest`, …) |
| A class of the core without the engine | its own `*Test` next to it |
| Reading or writing R4/R5 | `R4SupportTest`, `R5SupportTest`: every sample maps exactly and reads back as written |
| Validator adapters | `testrunner-validation-cli`, with the fake validator |
| A `testrunner.*` property | `RunConfigurationTest` (default, problems), `TestRunnerAutoConfigurationTest` (binding) |
| Command line, exit code, the whole application | `TestRunnerApplicationTest`, `RunCommandTest`, `StartFailureIT`, `EndToEndIT`, `ShutdownIT` |
| A service of the workbench | its class in `testrunner-workbench`, with `WorkbenchFixture` |
| A route, the security rules | `testrunner-workbench-web`: `ApiTest`, `AuthoringApiTest`, `RunsApiTest`, `SecurityTest`, `OpenApiContractTest` |
| A screen | Vitest in `testrunner-workbench-ui`, the flow in `testrunner-workbench-e2e` |
| Against the real thing | `HapiServerIT` (Docker), `RealValidatorIT` (`VALIDATOR_JAR`), the server lab (Docker) |
| Rules for the code and the documentation | `ArchitectureTest`, `WorkbenchArchitectureTest`, `SourceStyleTest`, `DocumentationTest` |

A changed sample or wiki TestScript also changes `EndToEndIT`, which pins the outcome of each.

## Conventions

* Unit tests `*Test` (surefire), integration tests `*IT` (failsafe). JUnit 5 and AssertJ, `@TempDir` for files. The name of a
  method says what happens (`crashedServerFallsBackToOneProcessPerValidationAndIsNotRestarted`).
* A double of one module stays in its `src/test`; one that several need goes into `testrunner-test-support`, its dependencies
  into that POM in compile scope. No `com.sun.*` there; HTTP servers are Jetty.
* Tests of the workbench name no particular IG and pin their suites to R4: `AUTO` takes the newest version a TestScript is
  valid in.

**Order by latches, not by delays.** A test that decides who is first by `delay` or `sleep` is flaky on a loaded machine
(`RunControlTest.failFastLetsTheRunningTestScriptsFinishInParallel` was: a 100 ms head start of the failing TestScript was
not enough, so the next one was started before fail-fast stopped the run). Block in `InMemoryFhirServer.beforeAnswer` on a
`CountDownLatch`, release it from a `RunListener` (`testScriptFinished` is called after fail-fast has acted), wait with a
limit (10 s) so a wrong test fails instead of hanging – and check a suspect test by repeating it (`@RepeatedTest(60)`) next
to CPU-heavy processes before trusting it. Time limits that are the subject of the test (`RunControlTest.LIMIT`) still use
real time.

## An engine test

```java
class FixturesTest extends EngineTestBase {

    @Test
    void autocreatesDependenciesFirstAndRewritesReferences() {
        harness.resource("patient", PATIENT)                   // Example_Instances file of fixture "patient"
                .add("ts", script().fixture("patient", true, false)
                        .test(test("t", op("read", "Patient", null, "patient", null, null), responseCode("200")))
                        .build());

        TestScriptResult result = harness.runOne();            // or run() for the RunResult

        assertThat(phase(result, "t").outcome()).isEqualTo(Outcome.PASS);
        assertThat(server.requestLines()).startsWith("POST /Patient");
    }
}
```

All builders of `Scripts` and settings of `Harness`: [engine tests](references/engine-tests.md). A TestScript must pass
`TestScriptChecks` to reach the server, else the result is a `Load` error.
