# Which test covers what

Look here for the class a new test belongs into.

## Unit, engine (`testrunner-core`, `core/engine/`, all extend `EngineTestBase`)

Covers: the engine through the real `TestRunner` with `Harness`

* `FixturesTest` (autocreate/autodelete)
* `OperationsTest`
* `AssertionsTest` (checks, fail vs. error, unsupported checks)
* `CapabilitiesTest`
* `ReferenceRewritingTest`
* `KeptRequestsTest` (`requestId`, `direction = request`)
* `ChecksBeforeSendingTest` (Load errors and warnings before anything is sent)
* `CheckModeTest` (`TestRunner.check`: Load phase only, nothing sent, no TestReports, validator only when validating)
* `SelectionTest` (`select.test-scripts`/`tests`, globs, left-out hint, `TestRunner.list`)
* `PhasesTest`
* `UnexpectedContentTest` (invalid JSON, a missing comparison value, a bug: `error` of the action, results kept, fixtures
  deleted)
* `PlaceholdersTest` (variables, placeholders in fixtures, `${testrunner.…}`)
* `TestRunnerTest` (serial suites, parallel runs, package suites, validator configuration problems)
* `RunControlTest` (timeouts, fail-fast, cancel, reports after an error or `reportNow`)
* `RunFolderTest` (communication log, masking, reports)
* `OAuth2Test`
* `SeveralServersTest` (a second `InMemoryFhirServer`; `harness.destination(n, FhirServerConfig)` = `suites[n].fhir-servers`,
  `Scripts.toDestination`, `script().destination(n)`, `requires(canonical, destination)`: routing, fixtures on each server,
  unmapped indexes, checks, capabilities per server, headers per server)

## Unit, core: tools on top of the runner (ADR-0028 P0)

Covers: events of a run, exchanges by request id, expression evaluation, assertion verdicts, IG resolution and description

* `RunEventsTest` (`testScriptStarted`/`actionFinished`/`testScriptFinished`: order, parallel, check mode, a throwing
  listener)
* `RunExchangesTest` (`report`)
* `ExpressionEvaluatorTest` (`evaluate`)
* `AssertionPreviewTest` and `AssertionPreviewMatchesRunTest` (same assertions in a real run and in the preview)
* `ImplementationGuidesTest` (`ig`: two IGs of its own through `FakePackageServer`, folders and files in a `@TempDir`; scans
  the `ig` sources for AT Core names) and `PackageRefTest`

## Unit, core (`testrunner-core`)

Covers: config defaults/problems, content helpers (`FhirElement`: JSON/XML alike, exact decimals, `minimumId` containment
rules), log format

* `RunConfigurationTest`
* `AccessTokensTest` (OAuth2 token fetch/renewal with a `MutableClock`)
* `PathEvaluatorTest`
* `ResourceContentTest`
* `FhirElementTest`
* `UrlEncodingTest`
* `CommunicationLogTest`
* `JdkHttpTransportTest` (the request timeout covers the body)
* `ExampleInstanceResolverTest`, `FixtureResolverTest` (contained or a file; what is missing is a problem)
* `PackageSuitesTest` (cache, download of a hand-built `.tgz` incl. pax long names, concurrent download, path traversal;
  against `FakePackageServer`: checksum match/mismatch/missing, wrong package in the archive, `2.1.x`, transitive
  dependencies, `#current` reuse/replace/offline, `#current$branch`, `dev` dependency → `current`, client closed)
* `TestReportWriterTest`
* `JUnitXmlReportWriterTest` (stays readable with control characters)
* `HtmlReportWriterTest` (escaping of hostile text, links into `communication/`)
* `FhirTemporalTest`
* `OperatorsTest` (typed comparisons, ADR-0016)
* `BodyTest` (bytes, charset, binary detection)

## Version modules (`testrunner-fhir-r4`, `-r5`)

Covers: every sample TestScript of the version maps exactly; detection cases; **the encoder: `read(write(t))` equals `t` for
every sample and for a TestScript with everything**, what a version cannot express, `ExpressionEvaluator` on the real engine

* `R4SupportTest`
* `R5SupportTest`

## Validator (`testrunner-validation-cli`)

Covers: process handling, arguments, server lifecycle, fallback, parallel use, first validation per configuration running
alone (latches/barriers, no fake-jar timing)

* `ValidatorCliProfileValidatorTest`
* `ValidatorServerProfileValidatorTest`
* `ValidatorAttachedProfileValidatorTest` (against `FakeValidatorServer`)
* `PackageCacheGateTest`

## Core: what a TestScript addresses and what it may hold (P4)

Covers: the editor's schema comes from the runner's own rules

* `ActionVocabularyTest` (every check and operation of the vocabulary is one `ActionRules` knows)
* `SelectionTest` (`Listed.destinations`)

## Core inspector (ADR-0038) and validator reader

Covers: what a run says about a TestScript without running it

* `TestScriptInspectorTest` (all problems at once with their place, fixtures from several folders, uses)
* `OperationOutcomeReaderTest` (line/col of an issue)

## Workbench generator API (`testrunner-workbench-generator-api`)

Covers: the generator contract; every generator extends the kit (it already found a generator that ignored `maxArtifacts`)

* `FakeGeneratorTest` (extends the **contract kit** `GeneratorContractTest`)
* `ArtifactNamesTest`
* `GeneratorOptionTest`

## Spring (`testrunner-spring-boot-autoconfigure`)

Covers: binding, defaults, replacing/adding beans

* `TestRunnerAutoConfigurationTest` (`ApplicationContextRunner`)

## App (`testrunner-app`)

Covers: CLI arguments, exit codes per `exit-on-skip`, `RunCommand.stop`; `ShutdownIT`: the app in a JVM of its own
(`java -cp <test class path> TestRunnerApplication`) against a slow server, SIGTERM ⇒ teardown + `junit.xml`, grace time over
⇒ reports with "Did not end"; whole app on the PoC samples with in-memory server + fake validator, real exit code 3,
contained fixtures in R4/R5; the wiki samples (`wikiSampleSuitePasses` with `docs/wiki/samples/first-suite.yml`,
`wikiMistakesAreReportedBeforeAnythingIsSent` – the Load messages quoted on `docs/wiki/samples.md`,
`wikiSamplesAreCheckedWithoutAServer` – its `--check` commands, `wikiSampleTestsAreSelectedByName` – its `--test` example);
`--check` on the samples without a server (`checkModeNeedsNoServerAndExitsWithOneForBrokenTestScripts`: exit 1, `check_…`
folder, no `testreports/`); selection (`selectedTestScriptsAndTestsRunTheOthersAreLeftOut`) and `--list` on stdout
(`listPrintsWhatWouldRunAndSendsNothing`)

* `TestRunnerApplicationTest`
* `UnknownPropertiesTest`
* `RunCommandTest`
* `EndToEndIT`
* `ShutdownIT`
* `StartFailureIT` (failsafe; exit code 2 when the application does not start)

## Browser (`testrunner-workbench-e2e`, ADR-0039; in every build, runs on request)

Covers: the workbench in Chrome/Chromium: the policy of ADR-0031 (every test fails on a CSP violation or a page error), the
editor, events, the flows from page to file on disk

* `ShellIT`
* `ServersAndExploreIT`
* `AuthorTestScriptsIT`
* `FixturesIT`
* `ValidatorsIT`
* `GenerateFromExchangeIT`
* `RunsIT`
* `SeveralServersIT`
* `GenerateFromCapabilityIT`
* `StructuredEditIT` (failsafe, `*IT`; skipped unless `-Pe2e`/`-Pfull`, `-Dworkbench.e2e=true` or env `WORKBENCH_E2E=true` –
  set it in the IDE run configuration, see `.run/`)

## Architecture (`testrunner-app`)

Covers: module boundaries; classes imported, not written with their full name, no unused import; links, names, paths and
versions in the documentation

* `ArchitectureTest` (ArchUnit)
* `SourceStyleTest` (reads the sources of all modules)
* `DocumentationTest` (reads every `.md`)

## Real validator (`testrunner-app`)

Covers: AT Core R4 incl. negative control, both modes

* `RealValidatorIT` (failsafe, only with env `VALIDATOR_JAR`)

## Real FHIR server (`testrunner-app`)

Covers: AT Core R4 + R5 and every sample against `hapiproject/hapi:v8.12.0-1` (three static `@Container`s, R4, R5 and
`R4_SECOND`, started once per class); a conditional update creates, then updates the same resource;
`testdata/several-servers` against R4 and `R4_SECOND` (fixtures on both servers under HAPI's own ids). Validation off

* `HapiServerIT` (failsafe, Testcontainers, `@Testcontainers(disabledWithoutDocker = true)`)

## Server lab (`testrunner-server-lab`)

Covers: expressions and paths on real HAPI responses, AT Core profiles per resource type, 422 OperationOutcomes, the
differences between R4 and R5; see [server lab](server-lab.md)

* `FhirPathOnResourcesIT`
* `PathsOnJsonAndXmlIT`
* `SearchBundlesIT`
* `AtCoreProfilesIT` (failsafe, `*IT`; **once per FHIR version, R4 and R5**; skipped without that version's server)
* `PlaygroundIT` prints, asserts nothing
* `LabScriptTest`
* `LabVersionsTest` (surefire, no server)

## Container images (CI only, `image.yml`)

Covers: as user 12345 and with the entry point replaced: `--check`; the license files are in `/licenses`; slim has no
validator; validator image: AT Core R4 with validation against HAPI passes, the negative control ends with exit code 1. A
Docker volume holds the project (bind mounts on macOS do not keep file owners)

* `ci/smoke-test-image.sh <image> slim|validator`; the GitHub Action (`uses: ./`)

## `HapiServerIT`

Containers: `hapi.fhir.enforce_referential_integrity_on_write=false`, `…_on_delete=false`, `allow_multiple_delete=true` (as
the PoC's compose file; with HAPI defaults the samples' deletes get `409`). Wait strategy `GET /fhir/metadata` 200, 3 min.
The image tag (`HapiServerIT.IMAGE`) is pinned to the minor release of `hapi-fhir.version`; patch releases may differ. Raise
both together. Expected sample outcomes are the same as in `EndToEndIT` (`stopTestOnFail` sample FAIL in `Test02`,
`validateProfile` and `delete` samples ERROR). On macOS with Rancher Desktop or Colima the Docker socket is not at
`/var/run/docker.sock` and the IT is skipped (build stays green); set `DOCKER_HOST` and
`TESTCONTAINERS_DOCKER_SOCKET_OVERRIDE` as described in `testrunner-build-and-run`. HAPI ignores the body id of a conditional
update, so D1-like request bugs need the in-memory server's stricter answers (`InMemoryFhirServer` returns 400 for a
differing body id).

## Test data

`r4/` AT Core R4 create, update, **negative control** (must fail); `r5/` AT Core R5 create, update; `samples/` 9 TestScripts
covering every operation type and many assertions (incl. `minimumId` on JSON and XML and `navigationLinks`), mostly R4,
`TestScript-testscript-delete.json` is R5 (and lacks its Example Instance – an expected error);
`TestScript-testscript-validateProfile.json` uses an undeclared profile id (`test1234`) – a Load error since
`TestScriptChecks` checks profiles. Each has `Test_Scripts/`, `Example_Instances/`, `Profiles/`. `several-servers/` (not from
the PoC): one R4 TestScript for destinations 1 and 2 (autocreate on both, read on each, copy from 1 to 2); needs
`fhir-servers.1` and `.2` – `EndToEndIT` and `HapiServerIT` run it. `EndToEndIT.sampleScriptsRunWithTheExpectedOutcomes` pins
the expected outcome of each sample – update it when changing samples.
