---
name: testrunner-workbench
description: The workbench of the FHIR TestScript Runner (TestRunnerOnJava), a local web application to explore a FHIR server, author TestScripts and fixtures, and run them – its services, REST API and openapi.yaml, security rules, workspace file workbench.yml, front end and demo. Use when touching testrunner-workbench, -generator-api, -web or -ui, adding a route, a screen, a generator or a persisted setting, or running the workbench.
---

# Workbench (ADR-0028 to 0040)

Read when the task needs it:
[authoring: TestScripts, fixtures, validators, generation, drafts, structured editor](references/authoring.md) ·
[runs and servers by destination](references/runs.md) · [front-end build](references/front-end.md) ·
[image and demo](references/demo.md) · its tests: skill `testrunner-testing`. For users: `docs/wiki/workbench.md`; modules:
`docs/wiki/modules/testrunner-workbench.md`, `docs/wiki/modules/testrunner-workbench-web.md`,
`docs/wiki/modules/testrunner-workbench-ui.md`.

A local web application to **explore** a server, **configure** servers, IG entries and suites, **author** TestScripts and
fixtures, and **run** them. One engine: it calls the runner (`TestRunner`, `FhirHttpClient`, `ExpressionEvaluator`,
`AssertionPreview`, `TestScriptInspector`, `ImplementationGuides`) and reimplements nothing.

## Modules and layering

| Module | Package | Rule |
|---|---|---|
| `testrunner-workbench-generator-api` | `workbench.generator` | the generator SPI + the contract kit (test-jar); depends on core only, knows nothing of services/Spring/web – an adapter of another library depends on this and nothing else of the workbench |
| `testrunner-workbench` | `workbench.{common,workspace,server,ig,suite,explore,validate,author,generate,run}` + `Workbench`, `WorkbenchConfig` | no Spring, no servlet, no HAPI, **core API only** (+ `ProfileValidators`, `ValidatorAttachedProfileValidator` of `validation.cli`, used in `ValidatorBackends` only); results are immutable records; no static state |
| `testrunner-workbench-web` | `workbench.web.{api,security,ui}` | the only place of Spring MVC/servlet; controllers call services and map, hold no rule, touch neither the core nor the store |
| `testrunner-workbench-ui` | npm project, no Java | TypeScript, Lit, CodeMirror 6, Vite; contract = `openapi.yaml` |

Package dependencies are acyclic: `workspace` (store and the **persisted records** `ServerProfile`, `IgEntry`, `Suite`, …) ←
`ig`, `suite` ← `server` (its *Check* uses suites and IGs) ← `explore`; `suite` ← `validate` ← `author` ← `generate` (which
also uses `explore`); `run` on top of `suite`, `server`, `ig`, `validate`, `explore`. The IG service is `IgEntries`
(`core.ig.ImplementationGuides` is the core's). `WorkbenchArchitectureTest` (in the web module) enforces it, plus nullness of
every public type and "nothing of the old modules knows the workbench". The core API list is **repeated** there (and in
`testrunner-app`'s `ArchitectureTest`); a new core type used from outside goes into both.

## Rules to keep

* **One gate for everything that enters a suite** (`TestScriptChecker`): read, check, validate; what does not pass is not
  written. `SuiteFiles` is the only writer, `Workspace.resolveInside` the one guard for a written path. Never join a name to
  a path elsewhere.
* **A run is the runner's run**, one at a time, on a thread of its own; events go out on one dispatcher thread (`EventStream`). A run's
  configuration is built twice from one path: with real values to run, with `${NAME}` to show.
* **Not validated is never valid**: the adapter's own refusal is the reason shown.
* The generator contract depends on the core only; a new generator extends `GeneratorContractTest`.

## The workspace and its file

`<workspace>/.workbench/workbench.yml`, owned by `WorkbenchStore`: read afresh per operation, written atomically (temp +
move), under a lock, sections it does not know kept, entries rewritten from the records. Sections are `Section<T>` keys
(`servers`, `igs`, `suites`, `validators`, `fixtures`); a service reads and writes through `store.list(Section.X)` /
`store.update(doc -> …)` – a cross-section check (an IG that a suite uses cannot be deleted) happens inside one `update`.
Persisted records have an explicit canonical constructor with `@Nullable` parameters that defaults nulls (as the core's
config records); `IgSource` writes `package` (a JSON name on a record component *and* its constructor parameter).
`Workspace.resolveInside` is the one guard for a written path (`..`, absolute, links); `locate` reads an absolute path as it
is.

## Credentials are references

A header named in `redactHeaders` and the OAuth2 secret may only be `${NAME}` (`References.isCredential`: an optional scheme
and one reference); a plain value is a `validation` problem that never repeats it. `ServerConnection` resolves them from the
environment (an injected `Function`) per request, collects the names that are unset into one problem, sends nothing then,
keeps one `AccessTokens` per profile while it is unchanged. Everything returned masks `redactHeaders`
(`HttpHeaders.redacted`); the communication log does the same.

## The explorer (`Explorer`, `ServerConnection`)

* A request = server id + a path **below its base** (`ServerConnection.target`): a URL only if below the base,
  `..`/`//host`/backslash/space refused before anything is sent; redirects are not followed (the transport is built with
  `followRedirects=false`); defaults (`Accept`, `Content-Type`) are visible in the exchange; a body only for POST/PUT/PATCH.
* The communication log is the runner's:
  `<workspace>/.workbench/explore/session_<time>/communication/explore/REQ-0001_GET_…`; request ids are unique per session;
  the last 200 exchanges are in memory (`find`), `raw` reads the files (`RunExchanges`).
* Evaluation (`BoundedEvaluator`): time limit, bounded pool (a full pool is `evaluation-busy`, not a queue), results cut;
  notes from `workbench/evaluation-notes.json` (each has `pinnedBy`). An expression that cannot be evaluated is the *result*,
  not an error.
* Preview: the request carries `test.action.assert` JSON; it is wrapped into a minimal TestScript, read by the version's
  reader, decided by `AssertionPreview.of(version, fhirPath)`. A version is the request's, else the server profile's, else
  the newest with a module.

## API (`/api/v1`) and its contract

`openapi.yaml` in `testrunner-workbench-web/src/main/resources/workbench/` is **hand-written**; `OpenApiContractTest` fails
if a mapped route is missing from it or the reverse, or if a schema's properties/`required` differ from the record's
(`@Nonnull`/primitive ⇒ required; `@JsonProperty` names counted; every schema must be used). So a new route or a changed
record = edit the controller, the record **and** the YAML; the front end regenerates `src/api/schema.d.ts`
(`npm run generate`) and its compile shows what to follow. Errors are problem details, `urn:testrunner:problem:<kind>`
(`WorkbenchException.Kind`); status in `ApiExceptionHandler.status`. Jackson 3 (Spring Boot 4) serializes the records with
`default-property-inclusion: non_null` (set in `application.yml`): optional = absent. Spring Boot's own problem-details
advice is **off** – `ApiExceptionHandler` extends `ResponseEntityExceptionHandler` and gives framework problems a stable type
(`ProblemDetail.getType()` is `null` for the default, not `about:blank`).

## Security (ADR-0031): `SecurityFilter`, `IndexController`, `SecurityStartupCheck`, `AccessToken`

Loopback bind (`server.address` default `127.0.0.1`; anything else refused at start unless `workbench.allow-remote` + fixed
token); `Host` checked (loopback names + `workbench.allowed-hosts`), `Origin` is the host and port of the
request or an allowed host; no CORS headers; token as the cookie
`workbench-token`, set by `/?token=…` (a GET) with a redirect that drops it; CSP on every response, `index.html` with a
**nonce per response** (`__CSP_NONCE__` in the page's `<meta name="csp-nonce">`). Every rule has a test in
`SecurityTest`/`StartupTest`/`ExplorerTest`/`ApiTest`.

## Running it

`java -jar testrunner-workbench-web/target/testrunner-workbench-web-0.1.0-SNAPSHOT-exec.jar --workspace=<dir>`, open the
printed link. `npm run dev` in the UI module proxies `/api` to it. With HAPI R4 and R5 and AT Core:
[the demo](references/demo.md).
