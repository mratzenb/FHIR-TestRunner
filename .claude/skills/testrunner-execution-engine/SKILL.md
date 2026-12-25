---
name: testrunner-execution-engine
description: How the FHIR TestScript Runner (TestRunnerOnJava) executes a TestScript – run flow, TestScriptExecution phase rules, outcomes (pass/fail/error/skip), operations and URL building, assertions (the sealed Check type, operators, unsupported checks), fixtures with autocreate/autodelete, variables, request ids and parallel execution. Use when changing or debugging engine behaviour in testrunner-core, adding an assertion type or operation, or explaining why a TestScript passed, failed or errored.
---

# Execution engine (`testrunner-core`, package `at.hl7.testing.runner.core.engine`)

Read when the task needs it: [run flow, check mode, selection, inspector](references/run-flow.md) ·
[operations and assertions, adding one](references/operations-and-assertions.md) ·
[fixtures and variables](references/fixtures-and-variables.md) ·
[capabilities and several servers](references/capabilities-and-destinations.md) ·
[run control and parallelism](references/run-control.md). For users: `docs/architecture.md` (execution semantics),
`docs/wiki/run-lifecycle.md`, `docs/wiki/fixtures.md`, `docs/wiki/variables.md`.

## Run flow, in short

1. `TestRunner.run` checks the configuration (a problem ⇒ `ConfigurationException`, exit code 2, nothing sent), resolves
   package suites, creates the `RunContext`.
2. `TestScriptDiscovery` lists the files, `Selection` keeps the selected ones, `RunScheduler` runs them, in parallel if
   configured.
3. `TestScriptLoader` maps each file to the neutral model and loads its fixtures.
4. `TestScriptChecks` finds everything that would fail in **every** run, before anything is sent ⇒ phase `Load` = `error`,
   all problems at once, each naming its place (`Test 'read', action 2: …`). What only may go wrong is a warning on the
   Setup.
5. `TestScriptExecution` checks the required capabilities, then setup → tests → teardown → autodelete, with an
   `ExecutionState` of its own.
6. Every request goes through `FhirHttpClient` (request id, log line, communication log); bodies are `model.Body`, bytes
   first.
7. `ReportPublisher` writes the reports once per started run, whatever ends it.

Check mode stops after step 4; `--list` only reads the files. The public facade for one text without a run is `TestScriptInspector`;
for one assertion on an exchange `AssertionPreview`.

## Phase and outcome rules (`TestScriptExecution`)

| Situation | Recorded | Effect |
|---|---|---|
| Assertion does not hold (`AssertionFailure`) | `fail` | phase continues |
| … with `stopTestOnFail` | `fail` | current phase stops; next test still runs |
| … with `warningOnly` | `pass` + warning | wins over `stopTestOnFail` |
| Action cannot be executed (`TestScriptException`, `ValidatorUnavailableException`, `FhirHttpClient.ExchangeFailedException`) | `error` | current phase stops |
| Action, fixture creation or autodelete throws any other `RuntimeException` (a bug) | `error` "Unexpected error: …", stack trace in the log | as above: results stay, teardown + autodelete run (`TestScriptExecution`, `AssertionDecision`, `FixtureManager`; `UnexpectedContentTest`) |
| `validateProfileId` while validation disabled (`ValidationSkipped`) | `pass` + warning | never a silent pass |
| Setup not `pass` | tests `skip` | teardown and autodelete still run |
| TestScript unreadable / invalid, or addresses > 1 server (`destination`) | phase `Load` `error` | other TestScripts continue |
| Server lacks a required `metadata.capability` | Setup + tests `skip`, differences listed | only `GET [base]/metadata` sent; no fixtures, no teardown |
| Required capability not checkable (statement not in Example Instances, no CapabilityStatement from server) | warning on Setup | TestScript runs |
| Content the version ignores (detection warnings, e.g. R5-only element in R4) | warning on the `Setup` phase (always present) | outcome unchanged |
| Assertion the runner cannot evaluate (`requestMethod`, `requestURL`, `manualEval`) | warning on the Setup before the run, `error` when it runs | its phase stops |
| `requestHeader` or configured header the HTTP client sets itself (`JdkHttpTransport.isSetByClient`: `Host`, …) | warning on the Setup before the run | sent without it, not in the log either |
| No FHIR server configured | `skip` | – |
| `execution.test-script-timeout` passed, run `timeout` passed or run cancelled (`Deadline.reason()`, asked before every setup/test action) | current phase `error` "Stopped before the next action: …", remaining tests `skip` | teardown + autodelete still run (never stopped); a running request is not interrupted |
| Run stopped (timeout, `RunControl.cancel`) or `fail-fast` after a `fail`/`error` – TestScript not started yet | `skip`, phase `Load` "Not started: …" (`TestScriptResults.notStarted`) | `RunScheduler` asks `RunControl.startReason()` before each start; fail-fast lets running ones finish |

Precedence: `error > fail > skip > pass` (`report.Outcome.and`, enum order `PASS, SKIP, FAIL, ERROR`).
Phases: `PhaseKind.LOAD | SETUP | TEST | TEARDOWN`. Exception choice is the API: throw `AssertionFailure` for "checked
and wrong", `TestScriptException` for "cannot be evaluated".

## Rules to keep

* What an action needs whatever its values are is in `ActionRules`, used before the run (`TestScriptChecks`), during it and
  by the workbench's editor. Do not repeat such a rule elsewhere.
* One decision for a run and a preview: `AssertionDecision.decide`. The sealed `Check` makes a new check fail to compile
  until every `switch` knows it.
* An assertion that finds nothing to compare with is an `error`, never a `fail` or a `pass`. Values are compared as typed
  (ADR-0016).
* Variables and fixtures are resolved at each use; actions are never reordered. Reference rewriting is a feature of this
  runner, not of the specification (ADR-0012).
* Nothing is interrupted: timeouts and cancel are checked between actions, so every request needs a limit of its own
  (`TimeLimitedHttp.send`; the JDK's own timeout ends with the headers).
* Results are reported in discovery order. Fixtures and server references are kept per server.

## Where to look

`TestScriptExecution` (rules), `ActionRules` (what an action needs, before and during the run),
`AssertionEvaluator` (checks), `RequestFactory` (URLs/headers/body),
`FixtureManager`, `VariableResolver`, `TestScriptChecks`, `CapabilityCheck`, `TestRunner` (orchestration: configuration
problems, run folder, selection, reports), `TestScriptRunner` (one TestScript: load → checks → execution),
`TestScriptResults` (builds its result), `RunListeners`, `RunScheduler` (serial suites, thread pool),
`ExecutionFactory` (`ExecutionEnvironment` of one execution: `FhirHttpClient`, communication log, headers, OAuth2,
`builtInValues`), `ReportPublisher` (report writers, summary log).
Docs: `docs/architecture.md` › Runtime view, Execution semantics, Open points; ADR-0004, ADR-0008, ADR-0013, ADR-0014,
ADR-0016; `CHANGELOG.md` for changes of results.
