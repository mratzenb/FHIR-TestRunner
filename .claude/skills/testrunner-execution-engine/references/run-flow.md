# Run flow in detail

From `TestRunner.run` to the reports, with the classes that do it. The short version is in the skill.

## Steps

1. `TestRunner.run(RunConfiguration)` – checks `RunConfiguration.problems()`, resolves suites with `package-id`
   (`source.PackageSuites` on `ig.PackageResolver`, ADR-0018, `AutoCloseable` – one `HttpClient` per resolution, closed by
   `TestRunner`: package cache, else download – releases from the registry verified against `dist.shasum`, `2.1.x` = highest
   patch, `#current[$branch]` = latest CI build per `qas.json`/`package.manifest.json`; `package.json` gives folder layout,
   FHIR version and `igs`; with the validator on, the dependencies transitively, verified, as IGs with the version found; a
   problem ⇒ `ConfigurationException`), unknown report formats and unsupported pinned versions,
   `ProfileValidator.configurationProblems()` (any problem ⇒ `ConfigurationException`, exit 2); creates a `RunContext` (run
   id `run_yyyy-MM-dd_HH-mm-ss-SSS` = run folder name under `output-dir`, run-wide `AtomicInteger` request counter;
   package-private), notifies `RunListener`s with `RunContext.info()` = `RunInfo` (run id, start, configuration, run folder –
   no counter, no tokens). Per TestScript, on its thread: `testScriptStarted(RunInfo, report.TestScriptStarted)` at the start
   of `runOne` (also in check mode; not for a TestScript that is not started),
   `actionFinished(RunInfo, report.ActionFinished)` for every operation and assertion (`TestScriptExecution.record` →
   package-private `ActionObserver` in `ExecutionEnvironment.actions`; never in check mode), then `testScriptFinished`.
2. `source.TestScriptDiscovery` lists files per suite (glob `include` relative to `Test_Scripts/`, stable order).
   Then `TestRunner.select` keeps what `RunConfiguration.select` selects (see Selection); the index counts
   only selected TestScripts.
3. Per file (`RunScheduler`: in parallel if `execution.parallelism > 1`) `TestScriptRunner`: `source.TestScriptLoader` detects or takes the
   pinned FHIR version, maps the file via that version's `FhirVersionSupport`, loads fixture resources: `#id` references from
   `TestScript.contained` (`ResourceContent.contained` on the file, JSON/XML, version-neutral; unknown id ⇒ Load error
   listing `containedIds`), others from `Example_Instances/` (`ExampleInstanceResolver`). `FixtureResolver` does both, for the
   run and for `TestScriptInspector`; missing resources are collected in `LoadedTestScript.problems()` and reported together
   with the problems of step 4. For those checks a missing resource is `{}`, so it is reported once.
4. Before anything is sent: `TestScriptChecks.problems(testScript, fixtureResources, builtInNames)` (unique
   fixture/responseId/requestId ids; a variable has at most one of expression/path/headerField, and at least one of them or a
   `defaultValue`; destinations: no index declared twice, and with several servers every operation names a declared one
   (`destinationProblems`, see [capabilities and destinations](capabilities-and-destinations.md)); `References` walks setup →
   tests → teardown in order: `ActionRules.problems(operation|assertion)` (see
   [operations and assertions](operations-and-assertions.md)), every `sourceId`/`targetId`/`compareToSourceId`/`minimumId`
   names a fixture with resource or a responseId kept **before** (else "is not there yet"), `targetId` fixture needs
   autocreate, every `${name}` (also in fixture resources, collected via `withValues`/`replaceText` +
   `VariableResolver.placeholders`) is defined, a used variable's source exists at that point, no last-response
   variable/assertion before the first operation, `validateProfileId` declared; ids containing `${` are skipped; only "fails
   in every run" problems, each placeholder reported once) and, if `validation.validate-test-scripts`, the validator checks
   the TestScript against its base spec. Problems ⇒ phase `Load` = `error`, all listed, nothing sent. Messages name the
   place: `Test 'read', action 2: …`.
5. `TestScriptExecution(loaded, ExecutionEnvironment)` (environment from `ExecutionFactory.create`: client, base,
   validator, profiles dir, IGs, `CapabilityCheck`, built-in values, rewriting, Setup warnings) checks
   `metadata.capability` (`CapabilityCheck`), then runs setup → tests → teardown with its own
   `ExecutionState` (fixtures, responses by `responseId`, last response). Helpers:
   `VariableResolver`, `RequestFactory`, `AssertionEvaluator`, `FixtureManager`, `PhaseRecorder`.
6. Every request goes through `http.FhirHttpClient` (request id, log line, communication folder). Bodies are
   `model.Body` throughout (bytes + charset + format, `text()` lazily decoded, `isText()`; M5.3): `FhirRequest.body()`
   and `FhirResponse.body()` are `Body`s, `JdkHttpTransport` sends/reads bytes (`FhirResponse.of(…, byte[])`), so a
   binary response kept by `responseId` is re-sent unchanged by `sourceId` (`RequestFactory` passes the `Body`).
7. `TestScriptResult`s → `RunResult` (in discovery order) → `ReportPublisher` (`ReportWriter`s, summary log) →
   `RunListener.runFinished` – exactly once per started run, whatever ends it (see [run control](run-control.md)).

## Check mode (F1, ADR-0014)

`TestRunner.check(configuration[, control])` = steps 1–4, then stop: same `start`/
`TestScriptRunner.run`, enum `RunMode` (`RUN`, `CHECK`). Per TestScript one phase `Load`: problems ⇒ `error`
(tests **not** added as skip), else `pass` with `WARNING:` messages (read warnings, `unsupportedWarnings`,
`orderWarnings`; in a run these go on the Setup) via `TestScriptRunner.checked`. Run id/folder `check_<timestamp>`
(`RunContext.start(…, kind)`); no server needed; `validator.configurationProblems()` only asked when
`validate-test-scripts` is on; fail-fast and `test-script-timeout` ignored, run timeout/cancel apply;
`ReportPublisher.publish(run, result, check)` skips format `testreport` and logs "===== Check …". App:
`--check` = `testrunner.mode=check` (`RunCommand.Mode`), exit codes as for a run.

## Selection (F2, ADR-0014)

`config.SelectConfig(testScripts, tests)` (globs; empty = all; blank entry ⇒
`problems()`), applied by package-private `engine.Selection` (`glob`: `*`/`?`, case-insensitive, whole text,
everything else literal). TestScript selected if a pattern matches file name ± extension, `name` or `url`, and – with
test patterns – one of its tests; unreadable file (`selects(source, null)`) only via a TestScript pattern on its file
name. Deciding by name/url/tests reads the file once (`TestScriptLoader.map` = read + map, no fixtures); a file-name
match (`selectsByFileName`, only without test patterns) reads nothing. In `runOne`, `selected(loaded, selection)`
→ `LoadedTestScript.withTestScript(testScript.withTests(selectedTests))`: deselected tests are neither run nor
reported (no `skip`), setup/teardown always run; log "Selected n of m TestScript(s) (…); k left out" and "x of y
test(s) selected: […]". `TestScriptChecks.problems(…, leftOut)` with `TestScriptChecks.keptBy(deselected tests)`:
an id kept only by a deselected test ⇒ Load error "…, which is kept by Test 'x', action 1, a test that is not
selected (testrunner.select.tests); select that test too" (reported once per id). `TestRunner.list(configuration)`
→ `List<TestRunner.Listed>` (index, suite, file, version, name, url, selected test names, testCount, problem): reads,
sends and writes nothing, no listeners. App: `--testscript`/`--test` (repeatable, comma-separated) →
`testrunner.select.*[i]`; `--list` = `testrunner.mode=list`, `RunCommand.list(listed, select)` prints to stdout, exit
0 (1 if a TestScript cannot be read). Tests: `SelectionTest`, `RunCommandTest`, `EndToEndIT`.

## Checking without running (`TestScriptInspector`, ADR-0038)

The public facade for tools: `inspect(body, pinnedVersion, exampleFolders)` reads a TestScript with the version's reader and
applies the checks of a run (`TestScriptChecks`, `ActionRules`) – **all** problems at once, each naming its place – and returns the fixtures (`Origin`: example instance / contained /
missing, the file), the order warnings and the `Use`s (where an element names a fixture). It uses
`FixtureResolver`, so the resolution is the run's. A run is not started, nothing is sent. A TestScript
that is valid in R4 and R5 is detected as the **newest**; pin the version to read it as another.
