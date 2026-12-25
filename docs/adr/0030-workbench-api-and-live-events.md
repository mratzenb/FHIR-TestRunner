# ADR-0030: Workbench API – REST and JSON, live events by server-sent events, one run at a time

**Status: accepted**, implemented 2026-12 (written 2026-12-05, revised 2026-12-07). Part of the [workbench vision](0028-workbench-vision-and-scope.md); the contract between
`testrunner-workbench-web` and `testrunner-workbench-ui` ([ADR-0029](0029-workbench-modules-and-layering.md)).

## Context
The front end needs to configure servers, send requests, evaluate expressions as the author types, edit TestScripts and start
runs it can follow. A run takes seconds to minutes; the engine reports per run and per TestScript through `RunListener`
(`runStarted`, `testScriptFinished`, `runFinished`) and can be stopped with `RunControl.cancel`
([ADR-0013](0013-run-control.md)). The results of a run are a folder (`result.json`, `communication/`, `report.html`); request
ids lead from an assertion to the exchanged bytes ([ADR-0007](0007-logging.md)). The runner is not thread-bound to one caller,
but its folders and the shared validators suggest one run at a time for one person.

## Decision
* **REST and JSON under `/api/v1`**, resources named by what the author handles. Errors are problem details (RFC 9457) with a
  stable `type` per kind (`validation`, `server-unreachable`, `path-outside-workspace`, `run-active`, `ig-unresolvable`,
  `generation-active`, `generator-failed`, …). The OpenAPI document
  `openapi.yaml` in the web module is the contract; a test checks that every mapped route is in it and the reverse.
* **The resources (v1)**

  | Resource | Operations |
  |---|---|
  | `/servers`, `/servers/{id}` | list, create, change, delete a server profile ([ADR-0032](0032-workspace-and-server-configuration.md)); `POST …/check` reads `GET [base]/metadata` and answers with the FHIR version, the software, the resource types and the profiles the server declares, set against the IGs of the suites that use it ([ADR-0036](0036-implementation-guides-and-profiles-in-the-workbench.md)) |
  | `/igs`, `/igs/{id}` | list, create, change, delete an IG entry (package id and version, folder, file; [ADR-0036](0036-implementation-guides-and-profiles-in-the-workbench.md)); `POST …/check` resolves it as a run would and answers with the resolved version, origin, checksum state, dependencies, FHIR version and problems; `GET …/profiles` the profiles it defines (canonical URL, name, type, kind, derivation) |
  | `/explore/requests` | `POST` sends a request (server id, method, a path **relative to the server's base**, headers, body, accept) and answers with the exchange |
  | `/explore/exchanges/{id}` | the exchange: request, response, timing; `…/raw` the bytes as `request.http` and `response.http`; `POST …/validate` against the base specification or a profile picked from the IGs of a suite |
  | `/explore/evaluations` | `POST` an exchange (or a body), a kind (`fhirpath`, `jsonpath`, `xpath`), an expression and a version: the values with their types, or the reason it cannot be evaluated |
  | `/explore/assertion-previews` | `POST` an exchange and an assertion: what the runner would decide, with its message ([ADR-0034](0034-authoring-testscripts-add-edit-generate.md)) |
  | `/suites`, `/suites/{s}/testscripts[/{file}]` | list; read and write a TestScript file; `…/check` (with profile coverage) and `…/validate` ([ADR-0035](0035-validating-testscripts-with-a-local-validator.md)) |
  | `/suites/{s}/igs` | the IGs bound to the suite; `PUT` replaces the list; the resolved state of each |
  | `/generators` | the generators of the workbench and of the adapters on the class path: id, label, what they accept (targets, FHIR versions), their **options** (name, type, default, allowed values), whether they are deterministic and whether they work locally ([ADR-0037](0037-external-generators.md)) |
  | `/generations`, `/generations/{id}` | `POST` starts a generation (generator, suite, version, target, options, seed) and answers `202` with the id; `GET` the status and, when finished, the drafts; `…/events` server-sent events; `…/cancel` |
  | `/drafts`, `/drafts/{id}` | drafts (modelled or text) with the artifacts they hold – TestScripts and fixtures – and the state of each check; `POST …/save` writes the whole result, after the author confirmed the list of files ([ADR-0034](0034-authoring-testscripts-add-edit-generate.md)) |
  | `/validators`, `/validators/{id}/check` | the validator profiles and their state |
  | `/runs`, `/runs/{id}` | `POST` starts (server, suites, selection, options) and answers `202` with the id; `GET` the status and, when finished, the result; the list is the run folders, whoever made them |
  | `/runs/{id}/events` | server-sent events |
  | `/runs/{id}/cancel`, `/runs/{id}/exchanges/{requestId}`, `/runs/{id}/report` | stop; the exchange of a request id; the HTML report |

* **The types of the API are records of the workbench**, mapped from the core's result records, not the core records
  themselves: the API can be versioned without touching the report types, and `result.json` stays a file format. Names follow
  the report model (`run`, `testScript`, `phase`, `action`, `requestId`) so one vocabulary runs from the engine to the screen.
* **Live events are server-sent events**, one way, over plain HTTP, no extra library on either side, reconnecting by
  `Last-Event-ID`. Events of a run: `run-started`, `testscript-started`, `action-finished`, `testscript-finished`,
  `run-finished`, `run-stopped`, each carrying the counters and the request id where there is one. Events of a generation:
  `generation-started`, `generation-progress` (a message and, if the generator knows it, a fraction), `generation-finished`,
  `generation-failed`, `generation-stopped`. `RunListener` gets
  **`testScriptStarted` and `actionFinished` as default no-op methods** (additive, so the listeners of the CLI and the
  auto-configuration are untouched); until then the UI shows progress per TestScript only. The engine calls listeners from
  the thread of the TestScript, possibly concurrently; the web module serializes them into the event stream.
* **One active run.** A second `POST /runs` while one runs answers `409 run-active`. One `RunControl` per run; `cancel` is
  `RunControl.cancel(reason)`, which, as in [ADR-0013](0013-run-control.md), is checked between actions and never kills a
  thread. Reports are written whatever ends the run.
* **One active generation**, separate from the run so that a long generation does not block a run: a second
  `POST /generations` answers `409 generation-active`. A generation is the same kind of resource as a run – `202`, events, cancel –
  because the generator behind it may be another project's code that takes minutes ([ADR-0037](0037-external-generators.md)). What a
  generator returns is mapped to the API's records like everything else; **the types of a library never appear in the API**.
* *Implemented in P0 (2026-12):* `RunListener.testScriptStarted(RunInfo, TestScriptStarted)` and
  `actionFinished(RunInfo, ActionFinished)` – default no-ops, called on the thread of the TestScript in the order started, each
  action, finished; `testScriptFinished` is also called for a TestScript that was not started, `testScriptStarted` is not. They
  carry the index and the result of the action (with its request id); problems outside an action (a fixture that could not be
  created) are in the TestScript's result only. **Runs use the CLI's folders**: `<workspace>/runs/run_<timestamp>/` with `result.json`, `communication/`, `report.html` and
  the effective configuration ([ADR-0032](0032-workspace-and-server-configuration.md)); history is a listing of that folder,
  so a run made by the CLI shows up, and a run of the workbench can be opened without it. A public lookup `exchange(requestId)`
  in the core `report` package replaces the package-private `ExchangeFolders`, so the workbench and `HtmlReportWriter` share it
  (implemented in P0: `RunExchanges.of(runFolder).find("REQ-0007")`, which reads nothing until asked and finds only ids of the
  form `REQ-<digits>`).
* **Responses are never trusted markup.** The API returns bodies as JSON strings; `/runs/{id}/report` is served with the CSP
  and `nosniff` headers of [ADR-0031](0031-workbench-security.md).
* **Evaluation is bounded**: an evaluation runs on a bounded pool with a timeout and a limit on the size of its result; a
  FHIRPath or regular expression that does not return is answered with a problem, not a hung request. So are a generation (a time
  limit and limits on the number and size of artifacts) and the resolution of an IG (the connect and request timeouts of
  `testrunner.http`, as in [ADR-0018](0018-package-resolution.md)).

## Alternatives
* *WebSocket* – two-way, which nothing here needs; more to get right through proxies and in tests. Commands are plain
  `POST`s.
* *GraphQL* – a query language for a handful of fixed views; more machinery than the screens need.
* *Server-rendered pages (Thymeleaf, htmx) with no JSON API* – the least front end, but it ties the pages to the controllers,
  leaves nothing for a CLI or an IDE plugin to call, and makes the front end module meaningless.
* *Several runs at once* – the validators, the package cache and the report folders are shared; one person rarely needs it.
  Reconsider with the first request.
* *Polling the run folder instead of events* – `result.json` appears only at the end; there is nothing to poll during a run.
* *A synchronous `POST /generators/{id}/generate`* – fine for a generator that builds a draft from an exchange in milliseconds,
  wrong for one that may take minutes and be cancelled; one shape for both is simpler than two.

## Consequences
* Two layers of records to keep in step (core results, API types); a mapper per resource and a test that a new core field is
  either mapped or consciously left out.
* The `RunListener` extension is the one change to the engine that the API needs; it is also what a CLI progress display could
  use.
* The OpenAPI document and the front end change together; the contract test is what keeps them honest. The front end's TypeScript
  types are generated from the document at build time ([ADR-0029](0029-workbench-modules-and-layering.md)), so a contract change
  that the front end does not follow fails its compile. The option schema a
  generator declares is part of that contract, so a form for a library the front end has never seen needs no front-end change.
* Open points: whether OpenAPI is written by hand or generated from the controllers (hand-written is the default here, to keep
  one more library out); paging of the run list; how long the event stream of a finished run is kept (the folder is the record).

## Update 2026-12: P1 – the resources that exist
`/workbench`, `/servers[/{id}][/check]`, `/igs[/{id}][/check|/profiles]`, `/suites[/{name}][/igs]`, `/explore/requests`,
`/explore/exchanges/{id}[/raw]`, `/explore/evaluations`, `/explore/assertion-previews` – in `openapi.yaml`, with `OpenApiContractTest`.
As decided, with these details:

* **Problem types** are `urn:testrunner:problem:<kind>`; the framework's own problems (a body that is no JSON, an unknown path, a
  wrong method) get a type too (`validation`, `not-found`, `http-405`). Status: `validation`, `path-outside-workspace` and
  `request-outside-server` 400, `not-found` 404, `conflict` 409, `server-unreachable` 502 (with the `requestId`, so the request that
  failed can be read from the communication log), `evaluation-timeout` 422, `evaluation-busy` 503. Optional values are absent, not
  `null`.
* **`GET /workbench`** is new: the FHIR versions that have a module and the headers that are secret, for the front end's forms.
* **`…/raw`** answers with JSON (`request`, `response`, `error` as text), read from the communication log of the session – also for an
  exchange that is no longer in memory; `GET /explore/exchanges/{id}` knows the last 200 of the session. Request ids are unique within a
  session (the folder of one start), not across starts.
* **The assertion of a preview** is the JSON of `TestScript.test.action.assert` in the FHIR version, read by that version's reader
  (the answer of the open point of [0034](0034-authoring-testscripts-add-edit-generate.md)); an evaluation says which engine it used.
* Not yet: `validate` of an exchange, `/suites/{s}/testscripts`, generators, drafts, validators, runs and every event stream (P2, P3; all of them exist now, see the updates below).

## Update 2026-12: P2 – the resources that exist
Added to P1's: `/validators[/{id}][/{id}/check]`, `/suites/{suite}/testscripts[/check|/validate|/{file}]`, `/suites/{suite}/fixtures[/check|/{file}|
/{file}/expectation]`, `/workspace/files`, `/generators`, `/generations[/{id}][/{id}/cancel|/{id}/events]`, `/drafts[/{id}][/{id}/artifacts/{artifactId}|
/{id}/save]`, `POST /explore/exchanges/{id}/validate` and `GET …/assertion-suggestions` – in `openapi.yaml`, with `OpenApiContractTest`, and over real
HTTP in `AuthoringApiTest`. As decided, with these details:

* **New problem types:** `check-failed` (422: nothing was written; `problems` lists what is wrong in the order of the gates – `Read:`, `Check:`,
  `Validate:`), `generation-active` (409), `generator-failed` (422: no such generator, off, or its settings cannot be used).
* **Add and edit are different routes:** `POST …/testscripts` adds a new file (a name that exists is a `conflict` unless `replace`), `PUT
  …/testscripts/{file}` replaces the file it names. **A check is a route, not a side effect:** `POST …/check` takes a text or a file and writes
  nothing, so an editor can call it as the author types. `GET /drafts/{id}` does not validate unless `?validate=true` – a validation takes as long as
  the validator does.
* **Generations** answer `202` with the generation; `GET` gives its state (`running`, `finished` with the draft id, `failed`, `cancelled`); **the
  events** are `text/event-stream` – `generation-started|progress|finished|failed|stopped`, the event id the sequence number, a client that
  reconnects sends `Last-Event-ID` and gets what it missed; the stream ends with the generation. One at a time (`409`), a time limit after
  which it is cancelled and failed, a limit on the number and size of artifacts.
* **What the front end needs to know, so it need not try:** `SuiteView.writable` – whether the folder is below the workspace; a suite outside it is read-only ([ADR-0031](0031-workbench-security.md)) and
  the pages disable every control that writes, with the reason, while the server still refuses a write (`path-outside-workspace`). `GET /drafts?suite=<name>` lists the drafts of one suite.
* **Known mismatch, left for P4:** the target of a generation has no field for the *text* of a CapabilityStatement – the front end sends it in `TargetSpec.reference`. No generator of this repository takes that
  target yet ([ADR-0034](0034-authoring-testscripts-add-edit-generate.md), [ADR-0037](0037-external-generators.md)); the contract gets a field of its own when the first one does.
* **Not yet:** runs and their events (P3), a `…/testscripts` listing with the validation state of each file (a list says nothing about
  validation, on purpose).

## Update 2026-12: P3 – the resources that exist
Added to P2's: `POST /runs/preview`, `/runs`, `/runs/{id}`, `/runs/{id}/cancel`, `/runs/{id}/events`, `/runs/{id}/exchanges/{requestId}`, `/runs/{id}/report`,
`/runs/{id}/effective-config`, `/runs/{id}/log` – in `openapi.yaml`, with `OpenApiContractTest`, and over real HTTP in `RunsApiTest`. As decided, with these details:

* **The id of a run is the name of its folder** (`run_2026-12-23_22-51-18-579`, or `check_…`), so the list is the folders of `<workspace>/runs/` whoever made them – a run of the
  command line shows up, one of the workbench opens after a restart. `POST /runs` answers `202` when the runner has **started** (it has then created the folder and told the listener) or has
  refused the configuration (`400 validation`, with the problems, as exit code 2 does on the command line); `409 run-active` while another runs. An id that is not of that shape, or a
  folder that is a link, is `not-found` before any path is built ([ADR-0031](0031-workbench-security.md)).
* **A preview first.** `POST /runs/preview` takes the same body and says what the run would do – the problems, the warnings, the environment variables that are not set, the TestScripts in
  order (`TestRunner.list`, so the selection of [ADR-0014](0014-author-workflow.md) is what it is on the command line), the suites with their IGs as resolved, and the configuration it
  would write. It resolves IGs as a run does and sends and writes nothing.
* **Two modes:** `run`, and `check` – `TestRunner.check`, nothing is sent, no server is needed, the folder is `check_<time>` (ADR-0014).
* **Events:** `run-started`, `testscript-started`, `action-finished`, `testscript-finished` and one of three that **end the stream** – `run-finished` (also after a time limit or
  fail-fast, and whatever the outcome), `run-stopped` (cancelled in the workbench), `run-failed` (the runner threw; the reports were written as far as the run had come). The data is a
  flat `RunEvent`: the sequence number (the event id, for `Last-Event-ID`), the counters, and the fields of the event that has them (TestScript, phase, action, outcome, request id). They are kept in
  memory for the last ten runs of the session, delivered by one dispatcher thread in order, so a slow client never holds a TestScript back; a run of an earlier start has no events – its folder is
  the record. A cancel answers with the state `stopping` until the run has ended; the stream then ends with `run-stopped`.
* **The result is the runner's:** `GET /runs/{id}` maps the `RunResult` – while the run goes TestScripts are `waiting`, `running` or `finished` (only a finished one has phases) – and for a run that
  has ended reads `result.json` back into the same record, so the workbench's runs and the command line's are shown by one mapping. `…/exchanges/{requestId}` is the exchange of the communication log
  (`RunExchanges`, ids of the form `REQ-<digits>` only), `…/report` is `report.html`, `…/effective-config` and `…/log` are text.
* **A secret given for one run** is `StartRun.secrets` (name → value); it is held by the configuration of that run, never returned and never written ([ADR-0032](0032-workspace-and-server-configuration.md)).
* **New problem type:** `run-active` (409).
* **Left:** paging of the history (200 folders), several runs at once, the events of runs of earlier starts.


## Update 2026-12: P4 – the resources that exist
* `POST /suites/{suite}/testscripts/structure` – a TestScript described by its parts after the edits asked for (nothing is written); `GET /testscript-schemas/{version}` – what an operation and an assertion can
  hold in a FHIR version ([ADR-0034](0034-authoring-testscripts-add-edit-generate.md)).
* `Suite` and `SuiteView` have `fhirServers` (destination → server name); `PlannedSuite.destinations` and `PlannedDestination` (the index, the server profile and its base URL) are in the preview; `ListedTestScript`,
  `TestScriptEntry` and `CheckedTestScript` say which `destinations` a TestScript addresses. All required, as the contract test demands of every non-null component.
* **The known mismatch of P2 is gone:** `TargetSpec.text` is the text of a CapabilityStatement – pasted, or the response body of one exchange – and `reference` is a reference again. The new generator `capability` is the first
  that takes the target kind `capability-statement`.

## Update 2026-12: one event stream for runs and generations
Runs and generations each had their own replay and subscriptions, and the two controllers the same code for server-sent events. A generation told its subscribers on the generator's thread, holding its lock, so a slow
client held the generator back, and a cancel with it. `workbench.common.EventStream` is used by both now: the events are kept, and one thread per service hands them out in order without a lock. `ServerSentEvents` in the
web module makes the response of either.

## Update 2026-12: a message of a phase has parts
`PhaseView.messages` was a list of texts: what concerns the phase, and a copy of what each action said. So the page *Runs* showed every failure twice and searched the texts for request ids to make buttons of them.
A message is a `PhaseMessageView` now (text, warning, the request and the fixture it is about), as in the core (`report.PhaseMessage`), and what an action says is with the action only. `result.json` of an older run is
still read.
