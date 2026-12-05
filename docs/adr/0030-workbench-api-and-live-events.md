# ADR-0030: Workbench API – REST and JSON, live events by server-sent events, one run at a time

**Status: proposed** (2026-12-05). Part of the [workbench vision](0028-workbench-vision-and-scope.md); the contract between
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
  stable `type` per kind (`validation`, `server-unreachable`, `path-outside-workspace`, `run-active`, …). The OpenAPI document
  `openapi.yaml` in the web module is the contract; a test checks that every mapped route is in it and the reverse.
* **The resources (v1)**

  | Resource | Operations |
  |---|---|
  | `/servers`, `/servers/{id}` | list, create, change, delete a server profile ([ADR-0032](0032-workspace-and-server-configuration.md)); `POST …/check` reads `GET [base]/metadata` and answers with the FHIR version, the software and the resource types |
  | `/explore/requests` | `POST` sends a request (server id, method, a path **relative to the server's base**, headers, body, accept) and answers with the exchange |
  | `/explore/exchanges/{id}` | the exchange: request, response, timing; `…/raw` the bytes as `request.http` and `response.http` |
  | `/explore/evaluations` | `POST` an exchange (or a body), a kind (`fhirpath`, `jsonpath`, `xpath`), an expression and a version: the values with their types, or the reason it cannot be evaluated |
  | `/explore/assertion-previews` | `POST` an exchange and an assertion: what the runner would decide, with its message ([ADR-0034](0034-authoring-testscripts-add-edit-generate.md)) |
  | `/suites`, `/suites/{s}/testscripts[/{file}]` | list; read and write a TestScript file; `…/check` and `…/validate` ([ADR-0035](0035-validating-testscripts-with-a-local-validator.md)) |
  | `/generators`, `/drafts` | the generators and what they need; drafts and their `POST …/save` ([ADR-0034](0034-authoring-testscripts-add-edit-generate.md)) |
  | `/validators`, `/validators/{id}/check` | the validator profiles and their state |
  | `/runs`, `/runs/{id}` | `POST` starts (server, suites, selection, options) and answers `202` with the id; `GET` the status and, when finished, the result; the list is the run folders, whoever made them |
  | `/runs/{id}/events` | server-sent events |
  | `/runs/{id}/cancel`, `/runs/{id}/exchanges/{requestId}`, `/runs/{id}/report` | stop; the exchange of a request id; the HTML report |

* **The types of the API are records of the workbench**, mapped from the core's result records, not the core records
  themselves: the API can be versioned without touching the report types, and `result.json` stays a file format. Names follow
  the report model (`run`, `testScript`, `phase`, `action`, `requestId`) so one vocabulary runs from the engine to the screen.
* **Live events are server-sent events**, one way, over plain HTTP, no extra library on either side, reconnecting by
  `Last-Event-ID`. Events of a run: `run-started`, `testscript-started`, `action-finished`, `testscript-finished`,
  `run-finished`, `run-stopped`, each carrying the counters and the request id where there is one. `RunListener` gets
  **`testScriptStarted` and `actionFinished` as default no-op methods** (additive, so the listeners of the CLI and the
  auto-configuration are untouched); until then the UI shows progress per TestScript only. The engine calls listeners from
  the thread of the TestScript, possibly concurrently; the web module serializes them into the event stream.
* **One active run.** A second `POST /runs` while one runs answers `409 run-active`. One `RunControl` per run; `cancel` is
  `RunControl.cancel(reason)`, which, as in [ADR-0013](0013-run-control.md), is checked between actions and never kills a
  thread. Reports are written whatever ends the run.
* **Runs use the CLI's folders**: `<workspace>/runs/run_<timestamp>/` with `result.json`, `communication/`, `report.html` and
  the effective configuration ([ADR-0032](0032-workspace-and-server-configuration.md)); history is a listing of that folder,
  so a run made by the CLI shows up, and a run of the workbench can be opened without it. A public lookup `exchange(requestId)`
  in the core `report` package replaces the package-private `ExchangeFolders`, so the workbench and `HtmlReportWriter` share it.
* **Responses are never trusted markup.** The API returns bodies as JSON strings; `/runs/{id}/report` is served with the CSP
  and `nosniff` headers of [ADR-0031](0031-workbench-security.md).
* **Evaluation is bounded**: an evaluation runs on a bounded pool with a timeout and a limit on the size of its result; a
  FHIRPath or regular expression that does not return is answered with a problem, not a hung request.

## Alternatives
* *WebSocket* – two-way, which nothing here needs; more to get right through proxies and in tests. Commands are plain
  `POST`s.
* *GraphQL* – a query language for a handful of fixed views; more machinery than the screens need.
* *Server-rendered pages (Thymeleaf, htmx) with no JSON API* – the least front end, but it ties the pages to the controllers,
  leaves nothing for a CLI or an IDE plugin to call, and makes the front end module meaningless.
* *Several runs at once* – the validators, the package cache and the report folders are shared; one person rarely needs it.
  Reconsider with the first request.
* *Polling the run folder instead of events* – `result.json` appears only at the end; there is nothing to poll during a run.

## Consequences
* Two layers of records to keep in step (core results, API types); a mapper per resource and a test that a new core field is
  either mapped or consciously left out.
* The `RunListener` extension is the one change to the engine that the API needs; it is also what a CLI progress display could
  use.
* The OpenAPI document and the front end change together; the contract test is what keeps them honest.
* Open points: whether OpenAPI is written by hand or generated from the controllers (hand-written is the default here, to keep
  one more library out); paging of the run list; how long the event stream of a finished run is kept (the folder is the record).
