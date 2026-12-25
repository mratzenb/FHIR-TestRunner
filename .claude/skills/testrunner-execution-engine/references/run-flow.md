# Run flow in the code

What happens in which order, what the checks find and what check mode and a selection do is in
`docs/wiki/run-lifecycle.md` and `docs/configuration.md`. This page says where it is in the code.

## Steps

1. **Start** (`TestRunner.start`, for `run` and `check`). `resolve` collects every configuration problem and throws one
   `ConfigurationException`: `RunConfiguration.problems()`, unsupported versions, unknown formats,
   `ProfileValidator.configurationProblems()`. Suites with a `package-id` go through `source.PackageSuites` (on
   `ig.PackageResolver`, `AutoCloseable`, one `HttpClient` per resolution; ADR-0018). `RunContext` is package-private: run id =
   folder name, the run-wide request counter. Listeners get `RunInfo`, without counter and tokens.
2. **Find.** `source.TestScriptDiscovery`, then `TestRunner.select`; the index counts selected TestScripts only.
3. **Load** (`RunScheduler` → `TestScriptRunner.run`, on the thread of the TestScript). `source.TestScriptLoader` → the version's
   `FhirVersionSupport` → `source.FixtureResolver`, which finds `#id` with `ResourceContent.contained` and everything else with
   `ExampleInstanceResolver`. A missing resource is no exception: it is in `LoadedTestScript.problems()` and is `{}` for the
   checks, so that it is reported once.
4. **Check** (`TestScriptRunner.checkAndExecute`): those problems, `TestScriptChecks.problems` and the validation of the
   TestScript, all in one `Load` error. In `TestScriptChecks`, `References` walks setup → tests → teardown in order and applies
   `ActionRules` to each action; placeholders are collected by `withValues`/`replaceText` with
   `VariableResolver.placeholders`. Only report what fails in **every** run; an id that contains `${` is skipped.
5. **Execute.** `ExecutionFactory.create` makes the `ExecutionEnvironment` (clients, validator, profiles, IGs,
   `CapabilityCheck`, built-in values, warnings for the Setup), `TestScriptExecution` runs the phases on its own
   `ExecutionState`. `PhaseRecorder` collects a phase.
6. **Send.** Every request goes through `http.FhirHttpClient`. Bodies are `model.Body` (bytes, charset, format; `text()` decoded
   when asked, `isText()`), so a binary response kept by `responseId` is sent again unchanged by `sourceId`.
7. **Report.** `TestScriptResults` builds each result, `ReportPublisher` writes the reports in discovery order.

Listener events per TestScript, from its thread: `testScriptStarted` (also in check mode, not for one that is not started),
`actionFinished` (`TestScriptExecution.record` → `ActionObserver` in `ExecutionEnvironment.actions`; never in check mode),
`testScriptFinished`.

## Check mode (ADR-0014)

`TestRunner.check` is the same path with `RunMode.CHECK`; `TestScriptRunner.checked` builds the result. It asks
`validator.configurationProblems()` only if it validates the TestScripts. `ReportPublisher.publish(run, result, check)` leaves
out the format `testreport`. App: `--check` = `testrunner.mode=check` (`RunCommand.Mode`).

## Selection (ADR-0014)

`config.SelectConfig` holds the globs, package-private `engine.Selection` applies them. Deciding by name, url or tests reads the
file once (`TestScriptLoader.map`, no fixtures); `selectsByFileName` reads nothing; an unreadable file is selected by its file
name only. `TestScriptRunner.selected` removes the tests (`LoadedTestScript.withTestScript`).
`TestScriptChecks.problems(…, leftOut)` with `keptBy(deselected tests)` names the test that keeps a missing response.
`TestRunner.list` returns `Listed`s, without listeners. App: `--testscript`/`--test` → `testrunner.select.*[i]`; `--list` =
`testrunner.mode=list`. Tests: `SelectionTest`, `CheckModeTest`, `RunCommandTest`, `EndToEndIT`.

## Checking without running (`TestScriptInspector`, ADR-0038)

The public facade for tools: `inspect(body, pinnedVersion, exampleFolders)` reads a text and applies the checks of a run, with
the same `FixtureResolver`. It returns the problems, the warnings, each fixture with its `Origin` and the `Use`s (where an
element names a fixture). A TestScript that is valid in R4 and R5 is detected as the **newest**; pin the version to read it as
another.
