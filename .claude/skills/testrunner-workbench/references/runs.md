# Runs in the code

Decided in ADR-0030 (API, events, history) and ADR-0032 (configuration of a run, secrets), each with its P3 update; servers by
destination in ADR-0019. The classes are listed in `docs/wiki/modules/testrunner-workbench.md`.

## Starting, watching, reading

* **`Runs`** calls `TestRunner.run` or `check`, on a thread of its own, one run at a time. `start` returns when the runner has
  *started* (the id is the name of the folder) or refused the configuration. The `TestRunner` of a run gets the run's own
  `RunListener`, the listeners of the application – the web module hands in the `RunListener` beans, that is how
  `RunLogFileListener` writes `testrunner.log` and the services stay free of Spring and Logback – and `Validators.forRun()`.
  If no validator answers, that is a `ValidatorUnavailableException` with every reason: an `error`, never a pass.
* **`RunConfigurations.plan(StartRun)`** builds the configuration and collects the problems in the words of the workbench, before
  anything starts; `Runs.preview` shows them with `TestRunner.list`. It is **built twice from one path**: with real values to run,
  with every variable left as `${NAME}` to show. So a secret cannot reach `effective-config.yml`; keep it that way for a new
  setting. `StartRun.secrets` is write-only, its `toString` names only the keys.
* **`EffectiveConfig` + `Yaml`** write `effective-config.yml`. Every string is quoted, so text is never structure. A new setting of
  the runner that a run can use is added there; `RunsApiTest` binds the file back with Spring's `Binder` and compares.
* **Events:** `RunEvent` is flat, `sequence` is the id of the server-sent event. `common.EventStream` keeps and delivers the events of
  runs and generations: one `Dispatcher` thread per service, in order, no lock held, so a slow client holds nothing back. An
  event implements `StreamEvent`; `ServerSentEvents.follow` in the web module makes the response.
* **History is the folders of `runs/`** (`RunFolders`): `result.json` is read back into the runner's `RunResult`, and `RunViews` maps
  it, for runs of the workbench and of the command line. An id must match the pattern of a run folder, a link is not followed,
  an exchange is found by `RunExchanges`.
* **The report** (`GET /runs/{id}/report`) is the one response that may be framed, by this origin only (`SecurityFilter`); the page
  shows it in `<iframe sandbox="">`.
* `OpenApiContractTest` names `RunEvent` by hand, because the handler returns an emitter.
* **Tests:** `RunsTest` needs a **moving clock** (`new WorkbenchFixture(workspace, cache, backends, clock)`), since a folder is named
  after the start of the run, and latches in `InMemoryFhirServer.beforeAnswer`, never sleeps. `RunValidatorTest`, `YamlTest`,
  `RunsApiTest`, `EventStreamTest`, front end `runs-*.test.ts`, browser `RunsIT`.

## Servers by destination

* `Suite.fhirServers` (destination → id of a server). `Suites.normalize` checks the index (up to `MAX_DESTINATION`) and the server;
  `usingServer` counts mapped servers too, for the conflict when one is deleted.
* `RunConfigurations` hands the map to `SuiteConfig.fhirServers`, real and shown, but not in check mode. A server chosen for the
  whole run does not replace a mapping. An unmapped destination is a **warning** of the preview, since the other TestScripts run.
* The indexes come from `TestScript.destinationIndexes()` (core) only.
* **Spring's YAML loader throws a `ClassCastException` on a numeric key**: write `"1": server`. `Yaml` quotes every key that does not
  start with a letter or is a reserved word of YAML 1.1.
* Front end: `lib/destinations.ts`, the form in `ui/suites.ts`. Tests: `SeveralServersRunsTest`, `SuitesTest`, `YamlTest`,
  `RunsApiTest`, `SeveralServersIT`.
