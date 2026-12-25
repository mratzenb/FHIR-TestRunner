# Runs

ADR-0028 (updates), 0019, 0030, 0031, 0032, 0036.

## Starting, watching, reading (P3)

* **`Runs` is the runner's run**: `TestRunner.run` (or `check`, `mode: check`: nothing sent, no server needed, folder
  `check_<time>`) with a `RunControl`, on a thread of its own, one run at a time (`run-active` 409). `start` returns when the
  runner has *started* (the answer has the id = the folder name, `run_2026-12-23_22-51-18-579`) or refused the configuration
  (`validation`, with the problems). Per run: a `TestRunner` with the run's own `RunListener` + the application's (the web
  module hands in the Spring context's `RunListener` beans: that is how `RunLogFileListener` writes `testrunner.log`; the
  services stay free of Spring/Logback) + `Validators.forRun()` (the runner's `ProfileValidator` port routed as authoring is:
  attached validators of the version, then the managed one; no answer = `ValidatorUnavailableException` with every reason =
  an *error* of that assertion, never a pass).
* **`RunConfigurations.plan(StartRun)`** builds the `RunConfiguration` from the profiles: suites (`Suites.use`: IGs as
  `name#version` found), the server (the request's, else the suite's; one server for all suites = `fhir-server`, else per
  suite), `reporting.output-dir = <workspace>/runs`, all five formats, `config.http()`/`packages()`/`redactHeaders()`,
  options → `ExecutionConfig`, `StartRun.testScripts/tests` → `SelectConfig`. Problems come in the words of the workbench
  *before* anything starts; `Runs.preview` shows them plus `TestRunner.list` (the TestScripts in order), warnings (no
  validator), missing environment variables and the effective configuration. **Built twice from one path**: with real values
  (to run) and with every variable left as `${NAME}` (to render) – so a secret cannot reach `effective-config.yml`.
  `StartRun.secrets` (name → value) wins over the environment for that run, is write-only, `toString` names only the keys.
* **`EffectiveConfig` + `Yaml`** write `effective-config.yml` (the `testrunner.*` tree; every string JSON-quoted so text is
  never structure; comments per IG: asked as … resolved to …; notes when several validators were routed). Pinned by
  `RunsApiTest` (bound back with Spring's `Binder`, `problems()` empty).
* **Events** (`RunEvent`, flat, `sequence` = SSE id, counters on every event): `run-started`, `testscript-started`,
  `action-finished`, `testscript-finished`, and one that ends the stream: `run-finished` / `run-stopped` (cancelled) /
  `run-failed`. Kept in memory for the last ten runs. `common.EventStream` keeps and delivers them, for runs and generations:
  **one `Dispatcher` thread** per service, in order, no lock held (a slow client never holds a TestScript or a generator back);
  `subscribe(id, afterSequence, consumer)`. An event implements `StreamEvent`; the web module turns a stream into
  server-sent events in `ServerSentEvents.follow`. Cancel = state `stopping` until the run ends. A run of
  an earlier start has no events: the folder is the record.
* **History = the folders of `runs/`** (`RunFolders`): `result.json` is read back into the runner's `RunResult`, so a CLI run
  and a workbench run are shown by one mapping (`RunViews`); a folder without a result is `incomplete`. A run id must match
  `(run|check)_<yyyy-MM-dd_HH-mm-ss-SSS>`, a link is not followed (`NOFOLLOW_LINKS`), an exchange is found by `REQ-<digits>`
  via `RunExchanges`.
* **The report** (`GET /runs/{id}/report`) is the one response that may be framed – by this origin: `SecurityFilter` gives it
  `frame-ancestors 'self'` + `SAMEORIGIN` (one policy, tested); the UI shows it in `<iframe sandbox="">`.
* **Web:** `RunsController` (`/runs/preview`, `/runs`,
  `/runs/{id}[/cancel|/events|/exchanges/{requestId}|/report|/effective-config|/log]`); `OpenApiContractTest` names
  `RunEvent` once (an SSE handler returns an emitter).
* **Tests:** `RunsTest` (needs a **moving clock**: `new WorkbenchFixture(workspace, cache, backends, clock)` – the folder is
  named after the start; latches in `InMemoryFhirServer.beforeAnswer`, never sleeps), `RunValidatorTest`, `YamlTest`,
  `RunsApiTest`, front end `runs-*.test.ts`, browser `RunsIT`.

## Servers by destination (P4)

* **Servers by destination** (ADR-0019): `Suite.fhirServers` (`Map<Integer,String>`, destination → server id; a 6-arg
  convenience constructor exists, the canonical one is what Jackson uses). `Suites.normalize` checks the index
  (1..`MAX_DESTINATION` = 20) and that the server exists; `usingServer` and the server's delete conflict include mapped
  servers. `RunConfigurations` hands the map to `SuiteConfig.fhirServers` (real *and* shown; **no mapping in check mode**), a
  run-wide server does not replace a mapping (warning). `TestScript.destinationIndexes()` (core) is the one source of a
  TestScript's indexes (`Destinations.indexes` delegates); `TestRunner.Listed.destinations()` feeds
  `ListedTestScript`/`PlannedSuite.destinations` (+`PlannedDestination`). Semantics: one index → mapped server, else
  suite/run server; several indexes → all mapped, no fallback; an **unmapped destination is a preview warning**, not a
  problem (`Runs`, run mode only). `EffectiveConfig` writes `fhir-servers`. **Spring's YAML loader throws a
  `ClassCastException` on a numeric map key**: write `"1": server` (docs, `config/dev-all.yml`); `Yaml` quotes every key that
  does not start with a letter or is a YAML 1.1 reserved word. UI: `lib/destinations.ts`, the form section *Servers by
  destination* in `ui/suites.ts`. Tests: `SeveralServersRunsTest`, `SuitesTest`, `TestScriptsTest`, `YamlTest`, `RunsApiTest`
  (bound back with `Binder`), core `SelectionTest`/`RunCommandTest`, `SeveralServersIT`.
