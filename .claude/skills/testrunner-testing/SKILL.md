---
name: testrunner-testing
description: How tests are written in the FHIR TestScript Runner (TestRunnerOnJava) – test levels, which test class covers what, the shared test doubles of testrunner-test-support (InMemoryFhirServer, FakeValidatorJar/FakeValidator, FakePackageServer, SampleData) and the core Harness/Scripts builders, the test data folders, and conventions. Use when writing, fixing or locating tests, adding a test double, or changing testdata/.
---

# Testing (ADR-0009)

No FHIR server and no real validator needed: `mvn verify` runs these tests in a few minutes; the network
is needed only for Maven artefacts and the packages of the front end (build commands: `testrunner-build-and-run`). With Docker running, `HapiServerIT` also runs (+~60 s); without, it
is skipped.

## Levels and where things are tested

| Level | Class | Covers |
|---|---|---|
| Unit, engine (`testrunner-core`, `core/engine/`, all extend `EngineTestBase`) | `FixturesTest` (autocreate/autodelete), `OperationsTest`, `AssertionsTest` (checks, fail vs. error, unsupported checks), `CapabilitiesTest`, `ReferenceRewritingTest`, `KeptRequestsTest` (`requestId`, `direction = request`), `ChecksBeforeSendingTest` (Load errors and warnings before anything is sent), `CheckModeTest` (`TestRunner.check`: Load phase only, nothing sent, no TestReports, validator only when validating), `SelectionTest` (`select.test-scripts`/`tests`, globs, left-out hint, `TestRunner.list`), `PhasesTest`, `UnexpectedContentTest` (invalid JSON, a missing comparison value, a bug: `error` of the action, results kept, fixtures deleted), `PlaceholdersTest` (variables, placeholders in fixtures, `${testrunner.…}`), `TestRunnerTest` (serial suites, parallel runs, package suites, validator configuration problems), `RunControlTest` (timeouts, fail-fast, cancel, reports after an error or `reportNow`), `RunFolderTest` (communication log, masking, reports), `OAuth2Test`, `SeveralServersTest` (a second `InMemoryFhirServer`; `harness.destination(n, FhirServerConfig)` = `suites[n].fhir-servers`, `Scripts.toDestination`, `script().destination(n)`, `requires(canonical, destination)`: routing, fixtures on each server, unmapped indexes, checks, capabilities per server, headers per server) | the engine through the real `TestRunner` with `Harness` |
| Unit, core: tools on top of the runner (ADR-0028 P0) | `RunEventsTest` (`testScriptStarted`/`actionFinished`/`testScriptFinished`: order, parallel, check mode, a throwing listener), `RunExchangesTest` (`report`), `ExpressionEvaluatorTest` (`evaluate`), `AssertionPreviewTest` and `AssertionPreviewMatchesRunTest` (same assertions in a real run and in the preview), `ImplementationGuidesTest` (`ig`: two IGs of its own through `FakePackageServer`, folders and files in a `@TempDir`; scans the `ig` sources for AT Core names) and `PackageRefTest` | events of a run, exchanges by request id, expression evaluation, assertion verdicts, IG resolution and description |
| Unit, core (`testrunner-core`) | `RunConfigurationTest`, `AccessTokensTest` (OAuth2 token fetch/renewal with a `MutableClock`), `PathEvaluatorTest`, `ResourceContentTest`, `FhirElementTest`, `UrlEncodingTest`, `CommunicationLogTest`, `JdkHttpTransportTest` (the request timeout covers the body), `ExampleInstanceResolverTest`, `PackageSuitesTest` (cache, download of a hand-built `.tgz` incl. pax long names, concurrent download, path traversal; against `FakePackageServer`: checksum match/mismatch/missing, wrong package in the archive, `2.1.x`, transitive dependencies, `#current` reuse/replace/offline, `#current$branch`, `dev` dependency → `current`, client closed), `TestReportWriterTest`, `JUnitXmlReportWriterTest` (stays readable with control characters), `HtmlReportWriterTest` (escaping of hostile text, links into `communication/`), `FhirTemporalTest`, `OperatorsTest` (typed comparisons, ADR-0016), `BodyTest` (bytes, charset, binary detection) | config defaults/problems, content helpers (`FhirElement`: JSON/XML alike, exact decimals, `minimumId` containment rules), log format |
| Version modules (`testrunner-fhir-r4`, `-r5`) | `R4SupportTest`, `R5SupportTest` | every sample TestScript of the version maps exactly; detection cases; **the encoder: `read(write(t))` equals `t` for every sample and for a TestScript with everything**, what a version cannot express, `ExpressionEvaluator` on the real engine |
| Validator (`testrunner-validation-cli`) | `ValidatorCliProfileValidatorTest`, `ValidatorServerProfileValidatorTest`, `ValidatorAttachedProfileValidatorTest` (against `FakeValidatorServer`), `PackageCacheGateTest` | process handling, arguments, server lifecycle, fallback, parallel use, first validation per configuration running alone (latches/barriers, no fake-jar timing) |
| Core: what a TestScript addresses and what it may hold (P4) | `ActionVocabularyTest` (every check and operation of the vocabulary is one `ActionRules` knows), `SelectionTest` (`Listed.destinations`) | the editor's schema comes from the runner's own rules |
| Core inspector (ADR-0038) and validator reader | `TestScriptInspectorTest` (all problems at once with their place, fixtures from several folders, uses), `OperationOutcomeReaderTest` (line/col of an issue) | what a run says about a TestScript without running it |
| Workbench generator API (`testrunner-workbench-generator-api`) | `FakeGeneratorTest` (extends the **contract kit** `GeneratorContractTest`), `ArtifactNamesTest`, `GeneratorOptionTest` | the generator contract; every generator extends the kit (it already found a generator that ignored `maxArtifacts`) |
| Spring (`testrunner-spring-boot-autoconfigure`) | `TestRunnerAutoConfigurationTest` (`ApplicationContextRunner`) | binding, defaults, replacing/adding beans |
| App (`testrunner-app`) | `TestRunnerApplicationTest`, `UnknownPropertiesTest`, `RunCommandTest`; `EndToEndIT`, `ShutdownIT`, `StartFailureIT` (failsafe; exit code 2 when the application does not start) | CLI arguments, exit codes per `exit-on-skip`, `RunCommand.stop`; `ShutdownIT`: the app in a JVM of its own (`java -cp <test class path> TestRunnerApplication`) against a slow server, SIGTERM ⇒ teardown + `junit.xml`, grace time over ⇒ reports with "Did not end"; whole app on the PoC samples with in-memory server + fake validator, real exit code 3, contained fixtures in R4/R5; the wiki samples (`wikiSampleSuitePasses` with `docs/wiki/samples/first-suite.yml`, `wikiMistakesAreReportedBeforeAnythingIsSent` – the Load messages quoted on `docs/wiki/samples.md`, `wikiSamplesAreCheckedWithoutAServer` – its `--check` commands, `wikiSampleTestsAreSelectedByName` – its `--test` example); `--check` on the samples without a server (`checkModeNeedsNoServerAndExitsWithOneForBrokenTestScripts`: exit 1, `check_…` folder, no `testreports/`); selection (`selectedTestScriptsAndTestsRunTheOthersAreLeftOut`) and `--list` on stdout (`listPrintsWhatWouldRunAndSendsNothing`) |
| Browser (`testrunner-workbench-e2e`, ADR-0039; in every build, runs on request) | `ShellIT`, `ServersAndExploreIT`, `AuthorTestScriptsIT`, `FixturesIT`, `ValidatorsIT`, `GenerateFromExchangeIT`, `RunsIT`, `SeveralServersIT`, `GenerateFromCapabilityIT`, `StructuredEditIT` (failsafe, `*IT`; skipped unless `-Pe2e`/`-Pfull`, `-Dworkbench.e2e=true` or env `WORKBENCH_E2E=true` – set it in the IDE run configuration, see `.run/`) | the workbench in Chrome/Chromium: the policy of ADR-0031 (every test fails on a CSP violation or a page error), the editor, events, the flows from page to file on disk |
| Architecture (`testrunner-app`) | `ArchitectureTest` (ArchUnit), `SourceStyleTest` (reads the sources of all modules), `DocumentationTest` (reads every `.md`) | module boundaries; classes imported, not written with their full name, no unused import; links, names, paths and versions in the documentation |
| Real validator (`testrunner-app`) | `RealValidatorIT` (failsafe, only with env `VALIDATOR_JAR`) | AT Core R4 incl. negative control, both modes |
| Real FHIR server (`testrunner-app`) | `HapiServerIT` (failsafe, Testcontainers, `@Testcontainers(disabledWithoutDocker = true)`) | AT Core R4 + R5 and every sample against `hapiproject/hapi:v8.12.0-1` (three static `@Container`s, R4, R5 and `R4_SECOND`, started once per class); a conditional update creates, then updates the same resource; `testdata/several-servers` against R4 and `R4_SECOND` (fixtures on both servers under HAPI's own ids). Validation off |
| Server lab (`testrunner-server-lab`) | `FhirPathOnResourcesIT`, `PathsOnJsonAndXmlIT`, `SearchBundlesIT`, `AtCoreProfilesIT` (failsafe, `*IT`; **once per FHIR version, R4 and R5**; skipped without that version's server); `PlaygroundIT` prints, asserts nothing; `LabScriptTest`, `LabVersionsTest` (surefire, no server) | expressions and paths on real HAPI responses, AT Core profiles per resource type, 422 OperationOutcomes, the differences between R4 and R5; see *Server lab* below |
| Container images (CI only, `image.yml`) | `ci/smoke-test-image.sh <image> slim\|validator`; the GitHub Action (`uses: ./`) | as user 12345 and with the entry point replaced: `--check`; the license files are in `/licenses`; slim has no validator; validator image: AT Core R4 with validation against HAPI passes, the negative control ends with exit code 1. A Docker volume holds the project (bind mounts on macOS do not keep file owners) |

**`HapiServerIT` details.** Containers: `hapi.fhir.enforce_referential_integrity_on_write=false`,
`…_on_delete=false`, `allow_multiple_delete=true` (as the PoC's compose file; with HAPI defaults the samples' deletes
get `409`). Wait strategy `GET /fhir/metadata` 200, 3 min. The image tag (`HapiServerIT.IMAGE`) is pinned to the minor release
of `hapi-fhir.version`; patch releases may differ. Raise both together. Expected sample outcomes are the same as in `EndToEndIT`
(`stopTestOnFail` sample FAIL in `Test02`, `validateProfile` and `delete` samples ERROR). On macOS with Rancher
Desktop or Colima the Docker socket is not at `/var/run/docker.sock` and the IT is skipped (build stays green); set
`DOCKER_HOST` and `TESTCONTAINERS_DOCKER_SOCKET_OVERRIDE` as described in `testrunner-build-and-run`.
HAPI ignores the body id of a conditional update, so D1-like request bugs need the in-memory server's stricter
answers (`InMemoryFhirServer` returns 400 for a differing body id).

**Order by latches, not by delays.** A test that decides who is first by `delay` or `sleep` is flaky on a loaded machine (`RunControlTest.failFastLetsTheRunningTestScriptsFinishInParallel` was: a 100 ms head start of
the failing TestScript was not enough, so the next one was started before fail-fast stopped the run). Block in `InMemoryFhirServer.beforeAnswer` on a `CountDownLatch`, release it from a `RunListener`
(`testScriptFinished` is called after fail-fast has acted), wait with a limit (10 s) so a wrong test fails instead of hanging – and check a suspect test by repeating it (`@RepeatedTest(60)`) next to CPU-heavy
processes before trusting it. Time limits that are the subject of the test (`RunControlTest.LIMIT`) still use real time.

Naming: unit tests `*Test` (surefire), integration tests `*IT` (failsafe). Test methods describe behaviour
(`crashedServerFallsBackToOneProcessPerValidationAndIsNotRestarted`). JUnit 5 + AssertJ; `@TempDir` for files.

## Workbench tests (skill `testrunner-workbench`)
`testrunner-workbench`: `WorkbenchFixture` (temp workspace + `FakePackageServer` with the tests' own `example.ig`/`other.ig` + an env map), `Samples` (TestScripts and resources,
R4 and R5) and one class per service, with `InMemoryFhirServer` as the server under test. P2: `StubBackends` (a `ValidatorBackends` whose answers the test sets – routing, refusals, IGs),
`ValidatorsAttachTest` (the real attach adapter against the `FakeValidatorServer`), `TestScriptsTest`, `FixturesTest`, `ExchangeGeneratorTest` (extends `GeneratorContractTest`),
`DraftsTest`, `GenerationsTest` (with the generator API's `FakeGenerator`: a test-jar of `testrunner-workbench-generator-api`, not of test-support – that module cannot see the core).
P3: `RunsTest` (a real run against `InMemoryFhirServer`; `new WorkbenchFixture(workspace, cache, backends, clock)` with a clock that moves – a run's folder is named after its start; wait for the last event with a latch, block a request with a latch in `beforeAnswer` to test one-at-a-time and cancel), `RunValidatorTest`, `YamlTest`. Pin suites to R4 in tests (`new Suite("s1","s1","R4",…)`): AUTO picks the newest version a TestScript is valid in. `testrunner-workbench-web`: `WebTestSupport` (shared `@SpringBootTest`, real HTTP, a raw socket for
`Host`/`Origin`), `SecurityTest`, `ApiTest`, `AuthoringApiTest`, `RunsApiTest` (P3: real HTTP, SSE, cancel, the report's frame policy, the effective configuration bound by Spring's `Binder`), `OpenApiContractTest`, `StartupTest`, `WorkbenchArchitectureTest`. `testrunner-workbench-ui`: Vitest (jsdom).
`NoParticularIgTest` in both Java modules fails if anything that ships names AT Core.

## Browser tests (`testrunner-workbench-e2e`, ADR-0039, `docs/wiki/modules/testrunner-workbench-e2e.md`)
Playwright **for Java**; the app runs in the test's JVM (`RunningWorkbench.get()`: free port, temp workspace, `InMemoryFhirServer` with `Patient/pat-1`, `FakePackageServer`, `FakeValidatorServer` on demand); a test extends
`BrowserTest` (fresh context, page, `workbench`; no cookie until `open()` uses the link). What must exist beforehand is made through `workbench.api(...)`/`suite(...)`/`server(...)`, the flow through the page, the outcome
read from page **and disk**. Rules learned: assert with `PlaywrightAssertions.assertThat(locator)` (retries; `innerText()` after a click is a race); no sleeps; CSS selectors pierce open shadow roots, but a
selector on an outer component also matches the editor beside it – scope (`wb-testscripts section`), `.first()` for the two `wb-problem`; `getByLabel` does not work because labels are not associated with fields
(`BrowserTest.field(form, "Label")` takes the input after the label); `window.confirm` is accepted by the base class (`dialogs`); the CSP does not stop `new Function` run through `page.evaluate` (CDP) – test an inline
`<script>` or `onclick` instead; a test that provokes a violation calls `takeViolations()`; a sandboxed `<iframe>` (the report) refuses the harness's init script: acknowledge exactly that with `takeViolations()` and never use a locator inside it (see `RunsIT`); the opt-in is an `ExecutionCondition` in the base class's extension – `@EnabledIf` on an abstract base class is *not* seen by its subclasses (the tests silently ran without the flag); names are `RunningWorkbench.unique(...)`. The fake validator says valid to everything without its marker, so the negative control
of an attached fake is *NOT READY* – that is what `ValidatorsIT` asserts.

`WorkbenchDocsIT` (same module) is **not a product test**: it makes the screenshots of `docs/wiki/workbench.md` against a workbench that is already running (`WORKBENCH_DOCS_LINK`, `WORKBENCH_DOCS_OUT`; skipped otherwise) – run it with `workbench-demo/screenshots.sh`; its steps are independent tests but the later ones need what earlier ones made (the bound IG, the generated TestScript), so run the class whole on a fresh workspace copy. Playwright's own assertion timeout is separate from the context's: the class sets `PlaywrightAssertions.setDefaultAssertionTimeout` because a real validator starts on first use.

## Server lab (`testrunner-server-lab`, ADR-0027, `docs/wiki/server-lab.md`)

Test-only module (`src/test/java`, package `at.hl7.testing.runner.lab`, nothing depends on it) for experiments against **real**
servers: HAPI v8.12.0-1 by `docker compose`, **R4** (`hapi`, `http://localhost:8090/fhir`) and **R5** (`hapi-r5`,
`http://localhost:8091/fhir`), not Testcontainers (`testrunner-server-lab/docker-compose.yml`). The AT Core StructureDefinitions of
`testdata/r4/Profiles` (15 of 16) and `testdata/r5/Profiles` (16 of 17; the retired `at-core-ext-patient-religion` is skipped in both)
are installed by the starter itself, from a package that a one-shot `curlimages/curl` container packs
(`hapi.fhir.implementationguides`, services `at-core-package` / `at-core-package-r5`; wiki: *How the AT Core profiles get into HAPI*);
`requests_enabled` validates a resource that **claims** a profile (422 + OperationOutcome), one without a claim is accepted; HAPI's
search cache is off.

* **Every `*IT` runs once per FHIR version**: `LabIT` carries `@EachVersion` (`@ParameterizedClass` over `LabVersions.enabled()`,
  `-Dlab.versions`, default `R4,R5`) and `@BeforeParameterizedClassInvocation connect(FhirVersion)`; a class needs a `@Parameter` field
  or JUnit does not resolve the argument for that method. In a test: `lab.version()`, `lab.server().atCoreProfile("at-core-patient")`
  (canonical `…/core/r4/…` or `…/r5/…`), and `if (lab.version() == FhirVersion.R5)` where the versions differ – pin both.
* `LabServer.connect(FhirVersion)`: `-Dlab.fhir-base-url` / `-Dlab.r5.fhir-base-url` (`LAB_FHIR_BASE_URL`, `LAB_R5_FHIR_BASE_URL`),
  else the lab's server of that version, started with the Docker CLI if absent (`lab.autostart`, `lab.docker`, `LAB_HAPI_PORT`,
  `LAB_HAPI_R5_PORT`); it checks `CapabilityStatement.fhirVersion` and the AT Core Patient profile; no server ⇒ JUnit assumption ⇒ that
  version's run skipped with the reason. A JVM removes only what **it** started at exit when `lab.stop-after-run` (set for failsafe,
  not in the IDE); child process output goes through `System.out` (inherited stdout makes Maven warn "Corrupted channel").
* `LabScript` has **no version**: `Lab.run(script)` writes it as the lab's version (`toJson(FhirVersion)`; R5 adds
  `assert.stopTestOnFail: false`) – `fixture`/`inlineFixture`, `read`/`search`/`create`/`validate`/`delete`/`fetch`,
  `status`/`header`/`expression`/`path`/`*SameAs`, `variableFrom…` – runs it with the real `TestRunner` (validation off, suite pinned
  to the version) into `target/lab-results/<r4|r5>/<name>/run_…/`; `LabResult.assertPassed()`, `.assertion(text)`, `.exchanges()`,
  `.request("REQ-0002")`/`.response(…)`. `Probe.connect(FhirVersion)` sends a request and prints what a FHIRPath/JSONPath/XPath gives
  (the runner's `FhirPathEvaluator` of the version and `PathEvaluator`); exchanges in `target/lab-results/<r4|r5>/probe/`, all wire
  traffic in `target/lab-results/wire.log`. `Examples.patientWithTwoSocialSecurityNumbers` is the negative example for both versions
  (`testdata/r5` has no `…NonConformantTestExample`); a new Example Instance needs a file in both `testdata/r4` and `testdata/r5`.
* Pinned quirks (a test each): `ofType(...)` is rejected by the HAPI engines of R4 **and** R5 (`is` works); several values vs `equals` ⇒
  FAIL listing them; JSONPath `length()`/`size()`, an XPath on JSON and a prefixed XPath find nothing without an error (`empty` passes);
  JSONPath on XML ⇒ ERROR; XPath string functions need `/@value`. **R4 vs R5**: `Patient.text.div` has no value in R5; the paging link
  is `previous` in R4, `prev` in R5; R5 lists the specification's profiles as `supportedProfile` too. A HAPI or runner change that
  moves one fails that test.
* Run it: `mvn -B -pl testrunner-server-lab -am verify -Dtest=NoSuchTest -Dsurefire.failIfNoSpecifiedTests=false
  -Dfailsafe.failIfNoSpecifiedTests=false` (+ `-Dit.test='PlaygroundIT#fhirPathOnAResource'`, `-Dlab.versions=R5`); with `-Dtest=` naming
  `LabScriptTest,LabVersionsTest` the two unit tests run as well; IDEA configurations in `.run/` (folder *Lab*; reload the Maven project
  once for the new module). Both HAPI containers need ~3 GiB of the Docker VM; the first request to a fresh server takes up to a minute.

## Shared test doubles – `testrunner-test-support`

Test code in `src/test/java` (`at.hl7.testing.runner.testsupport`), shared as test-jar; dependency snippet in
`testrunner-build-and-run`. Its own dependencies (Jackson, Jetty) are in **compile** scope: Maven passes a
test-jar's compile dependencies on to its users (in their test scope), but not its test-scoped ones.
Only Java SE + Jetty: no `com.sun.net.httpserver` (the compiler rejects it).

* **`InMemoryFhirServer`** – Jetty on `127.0.0.1`, free port, base `…/fhir`. `start("4.0.1")` (version for the
  CapabilityStatement, which announces read/vread/update/delete/history/create/search-type for Patient and
  Organization and transaction/batch), `baseUrl()`, `close()` (AutoCloseable). Supports create (201 + Location/ETag), read, vread,
  update, delete, history, crude search (all values contained in the JSON, a token `system|value` split into both;
  `_`-params ignored), conditional delete,
  conditional update (`PUT [type]?query`: 201 no match, 200 one match, 400 other body id, 412 several matches), `delay(Duration)` (every answer after a pause, for timeouts), `beforeAnswer(Consumer<Request>)` (a hook on the serving thread after the request is recorded and before it is answered – block on a latch there to put requests of parallel clients in a fixed order),
  `metadata`, batch/transaction (empty response Bundle), XML create (id rewritten, not stored). Hooks:
  `on(method, path, Answer.json(status, body))` fixes an answer (`Answer.bytes(status, contentType, byte[])` for a
  binary, e.g. a PDF); `requests()` (method, path, query, headers, body, `bytes`; `header(name)`), `requestLines()`
  (`"POST /Patient"`), `resource("Patient/1")`.
* **`FakeValidatorJar`** – `create(dir)` writes `dir/validator_cli.jar`: a manifest-only jar, `Main-Class`
  `FakeValidator`, `Class-Path` = absolute URLs of the test classes, Jetty and SLF4J (`FakeValidator` needs no
  Jackson; valid on the machine it was created on, per test run).
  The adapters start it with `java -jar` like the real one. `FakeValidator` behaviour:
  * Markers are constants of `FakeValidatorJar` (`INVALID_MARKER` = `"FAKE-VALIDATOR-INVALID"`, …); put them
    anywhere in the resource text, e.g. `"{\"resourceType\":\"Patient\",\"x\":\"" + FakeValidatorJar.INVALID_MARKER + "\"}"`.
  * process mode: writes an OperationOutcome to `-output` – one error per `INVALID_MARKER` in the file, else
    "All OK"; `SILENT_MARKER` ⇒ writes nothing, exit 1.
  * `server <port>`: `POST /validateResource[?profile=]` same outcomes; `CRASH_MARKER` ⇒ process halts;
    `HANG_MARKER` ⇒ never answers (hanging server);
    profile `UNRESOLVABLE_PROFILE` ⇒ HTTP 500; `POST /stop` ⇒ exits.
  * Settings (system property via `validation.jvm-arguments` `-DNAME=…`, or env): `FAKE_VALIDATOR_LOG=<file>`
    (one line per `process <profile>`, `start <args>`, `validate <profile> <content-type>`, `stop` – count calls; a
    start that fails via `FAKE_VALIDATOR_SERVER_FAILS` writes no `start` line), `FAKE_VALIDATOR_SERVER_FAILS` (exit 3
    at start), `FAKE_VALIDATOR_STARTUP_MILLIS` (slow start). In tests the JVM arguments go in through the
    `ValidationConfig` constructor (`jvmArguments`); see `ValidatorServerProfileValidatorTest.config(...)`.
* **`FakeValidatorServer`** – the fake validator as a server that is **already running** (a process of its own on a free port of
  `127.0.0.1`, started with `start(dir, engineArgs…)`, `url()`, `isRunning()`, `log()`, `validations()`, `close()` kills it); for the
  attach mode, the code under test must not start or stop it.
* **`StallingServer`** – sends the headers and the start of a body, then nothing (`url()`, `clientDisconnects(limit)`): time limits
  that must cover the whole response (`JdkHttpTransportTest`, `ValidatorAttachedProfileValidatorTest`).
* **`FakePackageServer`** – Jetty on `127.0.0.1`, free port: a package registry under `registry()`
  (`/registry/<name>` = npm-style versions with `dist.shasum`; `/registry/<name>/<version>` = 302 to `/cdn/…tgz`, as
  packages.fhir.org redirects) and a CI build server under `ciBuild()` (`/ci/ig/qas.json`,
  `/ci/ig/<org>/<repo>[/branches/<b>]/package.manifest.json` and `package.tgz`). `publish(name, version, archive)`
  lists the archive's SHA-1, `publish(…, shasum)` any (or `null` = none); `build(packageId, repo, branch|null,
  dateIso8601, manifestDate, archive)`; static `archive(name, version, fhirVersion, dependencies, files)`, `tgz(files)`,
  `sha1(bytes)`; `requests()` = paths asked for. Everything else is 404.
* **`SampleData`** – finds `testdata/` by walking up from the working directory: `r4()`, `r5()`, `samples()`,
  `testScript(suite, fileName)`; `wikiSamples()` = `docs/wiki/samples/` (the tested samples of the wiki page
  `docs/wiki/samples.md`: `first-suite/`, `mistakes/`, `first-suite.yml`). Changing one means changing the page.

New shared double: put it into `testrunner-test-support/src/test/java/at/hl7/testing/runner/testsupport/`, its
dependencies into that POM in compile scope. A double used by one module only stays in that module's `src/test`.

## Core engine tests – `Harness` and `Scripts` (`testrunner-core/src/test/java/at/hl7/testing/runner/core/engine/`)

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

`Scripts` (helpers on the model builders, `Operation.toBuilder()` etc.): `script()` builder (`destination`, `requires(canonical)`, `fixture`, `profile`, `variable`, `setup`,
`test`, `teardown`), `op(...)`, `check(Check[, Operator, value])`, `responseCode`, `warningOnly`, `stopTestOnFail`,
`on(assertion, sourceId)`, `onRequest(assertion)` (`direction = request`), `withHeaders`, `withRequestId`,
`toDestination`, `test(name, actions...)`. `Harness`: `resource(fixtureId, json)`, `exampleInstance(fileName, json)`
(e.g. a required CapabilityStatement), `validator(ProfileValidator)`, `parallelism(n)`, `oauth2(OAuth2Config)`,
`rewriteReferences(ReferenceRewriting)`, `limits(timeout, testScriptTimeout, failFast)`, `control(RunControl)`, `failingOn(name, Error)` (loading that TestScript throws), `listener(RunListener)`, `noServer()`, `validateTestScripts()` (the `validator` checks each TestScript), `formats(...)` (default junit, summary, json), `select(testScripts, tests)`; `run()`/`runOne()`, `check()` or `list()`. Each call gets a new `RunControl` unless `control(…)` was set for it (used once). `Scripts.script().named(name, url)` sets `TestScript.name`/`url` (default `TS`, `…/TestScript/ts`). `StubVersionSupport` throws `TestScriptFormatException` for content that is no prepared model (`harness.add(name, null)` = an unreadable file). A TestScript must pass `TestScriptChecks` to reach the server: an assertion needs an operation before
it, ids must name something, operators must fit their check, an operation must have what it needs to be built
(`ActionRules`) – otherwise the result is a Load error (that is what `ChecksBeforeSendingTest` tests). `Scripts.noEncoding(op)` sets
`encodeRequestUrl = false`.

## Test data (`testdata/`, from the PoC)

`r4/` AT Core R4 create, update, **negative control** (must fail); `r5/` AT Core R5 create, update; `samples/` 9
TestScripts covering every operation type and many assertions (incl. `minimumId` on JSON and XML and
`navigationLinks`), mostly R4, `TestScript-testscript-delete.json` is R5
(and lacks its Example Instance – an expected error); `TestScript-testscript-validateProfile.json` uses an undeclared
profile id (`test1234`) – a Load error since `TestScriptChecks` checks profiles. Each has `Test_Scripts/`, `Example_Instances/`, `Profiles/`.
`several-servers/` (not from the PoC): one R4 TestScript for destinations 1 and 2 (autocreate on both, read on
each, copy from 1 to 2); needs `fhir-servers.1` and `.2` – `EndToEndIT` and `HapiServerIT` run it.
`EndToEndIT.sampleScriptsRunWithTheExpectedOutcomes` pins the expected outcome of each sample – update it when
changing samples.
