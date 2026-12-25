# Core engine tests: `Harness` and `Scripts`

In `testrunner-core/src/test/java/at/hl7/testing/runner/core/engine/`.

`StubVersionSupport` hands prepared models to the real `TestRunner` (no HAPI in core tests). An engine test class
extends `EngineTestBase`: a fresh `InMemoryFhirServer` (`server`) and `Harness` (`harness`) per test in a `@TempDir`
(`dir`), the resources `PATIENT` and `ORGANIZATION`, and `phase(result, name)`. Add a test to the class of its
concern; a new concern gets a class of its own. Pattern inside such a class:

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

`Scripts` (helpers on the model builders, `Operation.toBuilder()` etc.): `script()` builder (`destination`,
`requires(canonical)`, `fixture`, `profile`, `variable`, `setup`, `test`, `teardown`), `op(...)`,
`check(Check[, Operator, value])`, `responseCode`, `warningOnly`, `stopTestOnFail`, `on(assertion, sourceId)`,
`onRequest(assertion)` (`direction = request`), `withHeaders`, `withRequestId`, `toDestination`, `test(name, actions...)`.
`Harness`: `resource(fixtureId, json)`, `exampleInstance(fileName, json)` (e.g. a required CapabilityStatement),
`validator(ProfileValidator)`, `parallelism(n)`, `oauth2(OAuth2Config)`, `rewriteReferences(ReferenceRewriting)`,
`limits(timeout, testScriptTimeout, failFast)`, `control(RunControl)`, `failingOn(name, Error)` (loading that TestScript
throws), `listener(RunListener)`, `noServer()`, `validateTestScripts()` (the `validator` checks each TestScript),
`formats(...)` (default junit, summary, json), `select(testScripts, tests)`; `run()`/`runOne()`, `check()` or `list()`. Each
call gets a new `RunControl` unless `control(…)` was set for it (used once). `Scripts.script().named(name, url)` sets
`TestScript.name`/`url` (default `TS`, `…/TestScript/ts`). `StubVersionSupport` throws `TestScriptFormatException` for
content that is no prepared model (`harness.add(name, null)` = an unreadable file). A TestScript must pass `TestScriptChecks`
to reach the server: an assertion needs an operation before it, ids must name something, operators must fit their check, an
operation must have what it needs to be built (`ActionRules`) – otherwise the result is a Load error (that is what
`ChecksBeforeSendingTest` tests). `Scripts.noEncoding(op)` sets `encodeRequestUrl = false`.
