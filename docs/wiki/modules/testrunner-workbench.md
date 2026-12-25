# testrunner-workbench

[Home](../README.md) › [Modules](README.md) › testrunner-workbench

The **services** of the workbench ([ADR-0028](../../adr/0028-workbench-vision-and-scope.md), phases P1, P2, P3 and P4): one class per job,
constructor injection, immutable records for results, **no Spring and no HTTP server** – a front end calls them, and so could a
CLI or an IDE plugin. It depends on `testrunner-core`, on Jackson (JSON and YAML), on [`testrunner-workbench-generator-api`](testrunner-workbench-generator-api.md) and – for two classes only,
`ProfileValidators` and `ValidatorAttachedProfileValidator` – on `testrunner-validation-cli`; the FHIR versions are found at run time.

## Packages and what is in them

| Package | Holds |
|---|---|
| `workbench` | `Workbench` (the services, wired on one workspace; owns what must be closed), `WorkbenchConfig` |
| `workbench.common` | `WorkbenchException` (a *kind* per problem type of the API), `Identifiers`, `References` (`${NAME}` references to environment variables), `EventStream` (the events of a run or a generation: kept, replayed, delivered in order by one thread per service, so that a slow client holds nothing back) |
| `workbench.workspace` | `Workspace` (the folder; **files only below it**, links included), `WorkbenchStore` (the one file the workbench owns, `.workbench/workbench.yml`: read afresh, written atomically, unknown sections kept), the persisted records `ServerProfile`, `OAuth2Profile`, `LastCheck`, `IgEntry`, `IgSource`, `Suite` |
| `workbench.server` | `ServerProfiles` (create, change, delete, **Check**), `ServerConnection` (sends through `FhirHttpClient` and the communication log, to configured servers only), `ServerCheck` |
| `workbench.ig` | `IgEntries` (entries; *Check* resolves as a run does by `core.ig`; profiles; `inspect` for a suite), `IgCheck`, `IgProfileView`, `IgView` |
| `workbench.suite` | `Suites` (a suite's folder, FHIR version, server and **bound IGs**), `SuiteView` (with `writable`: the folder is below the workspace), `SuiteIgs`, `SuiteFolders`, `SuiteUse` |
| `workbench.explore` | `Explorer` (send, exchange, raw, evaluate, preview), `BoundedEvaluator` (time limit, bounded pool), `EvaluationNotes` (`workbench/evaluation-notes.json`), `ExchangeValidator` (validate what an exchange returned) and the request and result records |
| `workbench.validate` | `Validators` (attached profiles in the workspace and the managed validator; routing by FHIR version and IGs; the negative control), `ValidatorBackends` (the only place that touches `validation-cli`), `ValidationView`, `ValidatorCheck` |
| `workbench.author` | `TestScripts` (list, read, check, validate, add, replace, delete), `TestScriptStructure` (P4: a TestScript as parts and actions, edits by the path of an element applied to the JSON text, the schema of an action per FHIR version built from the core's `ActionVocabulary`), `TestScriptChecker` (the gates: read → runner checks → validator → profile coverage), `Fixtures` (list with users, check, expectation, delete), `ProfileCoverage`, `SuiteFiles` (every write below a suite: plain names, atomic, no link followed, read-only outside the workspace), `ResourceText` and the views |
| `workbench.run` | `Runs` (**preview**, start, cancel, follow, history, the exchange, report, effective configuration and log of a run; one run at a time; a thread of its own; events kept for the last ten runs), `RunConfigurations` (the `RunConfiguration` of a run from the profiles – suites with their IGs resolved, the server with its references resolved, the problems before anything starts), `EffectiveConfig` + `Yaml` (`effective-config.yml`, rendered from a configuration whose credentials are references), `RunFolders` (the folders of `runs/`, `result.json` read back into the runner's `RunResult`; an id is a folder name and nothing else), `RunViews`, the records (`StartRun`, `RunOptions`, `RunPreview`, `RunView`, `RunSummary`, `RunEvent`, `TestScriptView`, …) |
| `workbench.generate` | `Generators` (the workbench's own plus those found by `ServiceLoader`; off until enabled if not local), `Generations` (one at a time, progress, events with replay, cancel, time limit, limits, secret scan), `Drafts` (`.workbench/drafts/<id>/`; saved as a whole, fixtures first), `ExchangeGenerator` (the generator `exchange`), `CapabilityGenerator` (the generator `capability`: smoke TestScripts from a pasted CapabilityStatement), `Suggestions` (assertions with a preview) |

The package dependencies run one way (`workspace` ← `ig`, `suite` ← `validate` ← `author` ← `generate`, `server` ← `explore` ← `generate`, and `run` on top of `suite`, `server`, `ig`, `validate` and `explore`), checked for cycles by the architecture test of
the web module.

## What it guarantees

* **One engine.** A request goes through `FhirHttpClient`, an expression is evaluated by `ExpressionEvaluator`, an assertion is read
  by the version's `readTestScript` and decided by `AssertionPreview`, an IG is resolved by `ImplementationGuides`. Nothing is a copy.
* **Requests only to configured servers** ([ADR-0031](../../adr/0031-workbench-security.md)): a server id and a path below its base –
  a URL is accepted only if it is below that base, `..` and another host are `request-outside-server`, a redirect is shown, never
  followed.
* **Credentials are references.** A header named in `redactHeaders` (default `Authorization`, `Proxy-Authorization`, `Cookie`,
  `Set-Cookie`) and the OAuth2 client secret may only be written as `${NAME}` (with an optional scheme: `Bearer ${TOKEN}`); a
  plain value is refused and never repeated in the message. The reference is resolved when a request is sent; a variable that is not
  set names itself and nothing is sent. What is returned masks these headers (`Bearer ***`, `HttpHeaders.redacted`).
* **Everything sent is on disk:** `<workspace>/.workbench/explore/session_<time>/communication/explore/REQ-0001_GET_Patient_1/…`,
  the runner's layout, read back by `RunExchanges`. Request ids are unique within a session; the last 200 exchanges are in memory.
* **Evaluation is bounded** (`EvaluationLimits`): 5 s, 4 at once (one more is `evaluation-busy`), 1000 values, 1 MB of values.
* **The gates of authoring** ([ADR-0034](../../adr/0034-authoring-testscripts-add-edit-generate.md), [ADR-0038](../../adr/0038-fixture-management-in-the-workbench.md)):
  whatever enters a suite – added, edited, imported, generated – is read by the version's reader, checked by `TestScriptInspector` (the runner's own checks,
  all problems at once), validated and compared with the suite's IGs. A TestScript that does not read, does not pass the checks or that the validator calls
  *invalid* is **not written**; one that could not be validated is written and says so. `SuiteFiles` is the only writer: a name is never a path, a write is atomic (`AtomicFiles`, also for `workbench.yml` and drafts),
  a link is not followed, a suite outside the workspace is read-only.
* **Validation never uses fewer definitions than the suite has.** The request is a run's (`ValidationRequest` with the suite's IGs as `name#version`
  and its `Profiles/` folder); an IG that cannot be resolved, or a profile that no IG defines, is *not validated* with the reason – never a silent pass.
  The negative control proves that a validator says *invalid* before it is trusted.
* **A generator gets data, not secrets** ([ADR-0037](../../adr/0037-external-generators.md)): no credential, no server URL; what it returns is
  limited in number and size, its names are made safe, and a result that holds the value of a credential is thrown away.
* **A run is the runner's run** ([ADR-0030](../../adr/0030-workbench-api-and-live-events.md), [ADR-0032](../../adr/0032-workspace-and-server-configuration.md)): `TestRunner.run` or `check` with a `RunControl`, a `RunConfiguration` built from the profiles
  (`reporting.output-dir` is `<workspace>/runs`, so the folder is the command line's and history is a listing of it), the validators of the workbench routed per request (`Validators.forRun()`),
  and a listener that turns what the engine reports into events. What keeps it from starting is a problem *before* it starts (`preview` shows them without starting). A value typed for one run
  (`StartRun.secrets`) is in that run's configuration only; `effective-config.yml` is rendered from a configuration built with every variable left as `${NAME}`, so a credential cannot be in it.
  One run at a time (`run-active`); cancel is `RunControl.cancel` – checked between actions, the teardown runs, the reports are written.
* **Nothing names an IG.** `NoParticularIgTest` scans what the module ships for AT Core; the tests run with two IGs of their own
  (`example.ig`, `other.ig`) from a `FakePackageServer`.

## Tests

`WorkbenchFixture` (a workspace, a package registry and two small IGs of the tests' own, an environment map), `Samples` (TestScripts and
resources in R4 and R5) and then one test class per service: `WorkspaceTest`, `WorkbenchStoreTest`, `IgEntriesTest`, `SuitesTest`, `ServerProfilesTest`
(with `InMemoryFhirServer`), `ExplorerTest` (the rules of where a request may go, credentials never shown or written, evaluation, previews on R4 and R5),
`BoundedEvaluatorTest`, `EventStreamTest`, `IdentifiersAndReferencesTest`, `NoParticularIgTest`, `WorkbenchTest`; for P2 `ValidatorsTest` (with the stub `StubBackends`),
`ValidatorsAttachTest` (the real attach adapter against the `FakeValidatorServer`, including the negative control catching a validator that never says
invalid), `TestScriptsTest`, `FixturesTest`, `ExchangeGeneratorTest` (extends the contract kit of the generator API), `DraftsTest`, `GenerationsTest`
(with the `FakeGenerator`: progress, cancel, time limit, limits, secret scan); for P3 `RunsTest` (preview and what keeps a run from starting, a run and its folder, events in order, reconnecting,
selection, a failing assertion, an exchange, check, one at a time and cancel, secrets written nowhere – every file below the workspace is read for the value –, history and a reread after a restart, ids that are
not folders and a link that is not followed), `RunValidatorTest` and `YamlTest`; for P4 `TestScriptStructureTest` (the schema held against the R4 and R5 readers, every edit, atomicity), `CapabilityGeneratorTest` (extends the contract kit), `CapabilityRunTest` (what it generates passes against the in-memory server) and `SeveralServersRunsTest` (the mapping: plan, warnings, effective configuration, a run against two servers). `WorkbenchFixture` can take a clock: the folder of a run is named after its start, so a test that runs twice needs one that moves.

See also: [testrunner-workbench-generator-api](testrunner-workbench-generator-api.md), [testrunner-workbench-web](testrunner-workbench-web.md), [testrunner-workbench-ui](testrunner-workbench-ui.md).
