---
name: testrunner-workbench
description: The workbench of the FHIR TestScript Runner (TestRunnerOnJava, ADR-0028 to ADR-0037, phase P1 Explore) – the three modules testrunner-workbench (services), testrunner-workbench-web (REST, security, exec jar) and testrunner-workbench-ui (npm project), the workspace file workbench.yml, server profiles with credentials as references, IG entries and suites, the explorer (request, evaluation, assertion preview), the API contract openapi.yaml, the security rules and how they are tested, and the front-end build. Use when touching any of the workbench modules, its API or its security, adding a route or a screen, or running the workbench.
---

# Workbench (ADR-0028 … 0037; P0 foundations and P1 Explore are implemented)

A local web application: **explore** a server (request, exchange, evaluate FHIRPath/JSONPath/XPath as you type, preview an
assertion), **configure** servers, IG entries and suites. Authoring (P2), running (P3) and more (P4) are not built. One engine – the
workbench calls `FhirHttpClient`, `ExpressionEvaluator`, the version's `readTestScript`, `AssertionPreview`, `ImplementationGuides`;
it reimplements nothing. Wiki: `docs/wiki/modules/testrunner-workbench*.md`.

## Modules and layering
| Module | Package | Rule |
|---|---|---|
| `testrunner-workbench` | `workbench.{common,workspace,server,ig,suite,explore}` + `Workbench`, `WorkbenchConfig` | no Spring, no servlet, no HAPI, **core API only**; results are immutable records; no static state |
| `testrunner-workbench-web` | `workbench.web.{api,security,ui}` | the only place of Spring MVC/servlet; controllers call services and map, hold no rule, touch neither the core nor the store |
| `testrunner-workbench-ui` | npm project, no Java | TypeScript, Lit, CodeMirror 6, Vite; contract = `openapi.yaml` |

Package dependencies are acyclic: `workspace` (store and the **persisted records** `ServerProfile`, `IgEntry`, `Suite`, …) ← `ig`,
`suite` ← `server` (its *Check* uses suites and IGs) ← `explore`. The IG service is `IgEntries` (`core.ig.ImplementationGuides` is the
core's). `WorkbenchArchitectureTest` (in the web module) enforces it, plus nullness of every public type and "nothing of the old modules knows the
workbench". The core API list is **repeated** there (and in `testrunner-app`'s `ArchitectureTest`); a new core type used from outside
goes into both.

## The workspace and its file
`<workspace>/.workbench/workbench.yml`, owned by `WorkbenchStore`: read afresh per operation, written atomically (temp + move), under a lock,
sections it does not know kept, entries rewritten from the records. Sections are `Section<T>` keys (`servers`, `igs`, `suites`); a service
reads and writes through `store.list(Section.X)` / `store.update(doc -> …)` – a cross-section check (an IG that a suite uses cannot be
deleted) happens inside one `update`. Persisted records have an explicit canonical constructor with `@Nullable` parameters that defaults
nulls (as the core's config records); `IgSource` writes `package` (a JSON name on a record component *and* its constructor parameter).
`Workspace.resolveInside` is the one guard for a written path (`..`, absolute, links); `locate` reads an absolute path as it is.

## Credentials are references
A header named in `redactHeaders` and the OAuth2 secret may only be `${NAME}` (`References.isCredential`: an optional scheme and one
reference); a plain value is a `validation` problem that never repeats it. `ServerConnection` resolves them from the environment (an
injected `Function`) per request, collects the names that are unset into one problem, sends nothing then, keeps one `AccessTokens` per
profile while it is unchanged. Everything returned masks `redactHeaders` (`HttpHeaders.redacted`); the communication log does the same.

## The explorer (`Explorer`, `ServerConnection`)
* A request = server id + a path **below its base** (`ServerConnection.target`): a URL only if below the base, `..`/`//host`/backslash/space
  refused before anything is sent; redirects are not followed (the transport is built with `followRedirects=false`); defaults
  (`Accept`, `Content-Type`) are visible in the exchange; a body only for POST/PUT/PATCH.
* The communication log is the runner's: `<workspace>/.workbench/explore/session_<time>/communication/explore/REQ-0001_GET_…`; request ids
  are unique per session; the last 200 exchanges are in memory (`find`), `raw` reads the files (`RunExchanges`).
* Evaluation (`BoundedEvaluator`): time limit, bounded pool (a full pool is `evaluation-busy`, not a queue), results cut; notes from
  `workbench/evaluation-notes.json` (each has `pinnedBy`). An expression that cannot be evaluated is the *result*, not an error.
* Preview: the request carries `test.action.assert` JSON; it is wrapped into a minimal TestScript, read by the version's reader, decided by
  `AssertionPreview.of(version, fhirPath)`. A version is the request's, else the server profile's, else the newest with a module.

## API (`/api/v1`) and its contract
`openapi.yaml` in `testrunner-workbench-web/src/main/resources/workbench/` is **hand-written**; `OpenApiContractTest` fails if a mapped
route is missing from it or the reverse, or if a schema's properties/`required` differ from the record's (`@Nonnull`/primitive ⇒ required;
`@JsonProperty` names counted; every schema must be used). So a new route or a changed record = edit the controller, the record **and** the YAML;
the front end regenerates `src/api/schema.d.ts` (`npm run generate`) and its compile shows what to follow. Errors are problem details,
`urn:testrunner:problem:<kind>` (`WorkbenchException.Kind`); status in `ApiExceptionHandler.status`. Jackson 3 (Spring Boot 4) serializes the
records with `default-property-inclusion: non_null` (set in `application.yml`): optional = absent. Spring Boot's own problem-details advice
is **off** – `ApiExceptionHandler` extends `ResponseEntityExceptionHandler` and gives framework problems a stable type (`ProblemDetail.getType()`
is `null` for the default, not `about:blank`).

## Security (ADR-0031) – `SecurityFilter`, `IndexController`, `SecurityStartupCheck`, `AccessToken`
Loopback bind (`server.address` default `127.0.0.1`; anything else refused at start unless `workbench.allow-remote` + fixed token);
`Host`/`Origin` checked (loopback names + `workbench.allowed-hosts`; no CORS headers); token as the cookie `workbench-token`, set by
`/?token=…` (a GET) with a redirect that drops it; CSP on every response, `index.html` with a **nonce per response** (`__CSP_NONCE__` in the
page's `<meta name="csp-nonce">`). Every rule has a test in `SecurityTest`/`StartupTest`/`ExplorerTest`/`ApiTest`.

## Tests
* Services: `WorkbenchFixture` (temp workspace, `FakePackageServer` with two IGs of the tests' own – **none is AT Core**, an env map),
  one test class per service; `NoParticularIgTest` scans `src/main` for AT Core names (also in the web module).
* Web: `WebTestSupport` (`@SpringBootTest` on a random port, one shared context; `LocalServerPort` is `org.springframework.boot.test.web.server`),
  real HTTP with the cookie, and **`raw(...)` on a socket** for `Host`/`Origin` (the JDK client refuses `Host`). A raw request with `Content-Length`
  must send its body, else the server waits for it (minutes). `ApplicationBuilder.properties(...)` are *default* properties – use arguments to
  override `application.yml`. A test-scoped dependency in the web POM **overrides** a compile dependency that arrives transitively (it once
  dropped `jackson-dataformat-yaml` from the exec jar while all tests passed): smoke-test the exec jar after changing dependencies.
* Front end: Vitest + jsdom (`test/`), CodeMirror stood in for by `vi.mock('../src/ui/editor')`; the logic in `src/lib` is pure.
  A browser run (Chrome headless + puppeteer-core, `pierce` selectors do not cross a descendant combinator – walk shadow roots by hand) is how
  the whole was verified once; it is not part of `verify`.

## Front-end build (`testrunner-workbench-ui`)
`frontend-maven-plugin`: install Node (`node.version`, `node.download.root`), `npm ci --ignore-scripts`, `typecheck`, `lint` (includes
`check-lockfile.mjs`: **the lockfile must name `https://registry.npmjs.org/` only** – after an install through a mirror, `sed` its prefix),
`vite build` into `target/classes/META-INF/resources` + `check-dist.mjs` (no inline script/handler/`style`, nonce placeholder, no `eval`),
`vitest`, SBOM (`META-INF/bom-npm.json`). `-Dfrontend.skip=true` skips all (no UI in the jar); `-DskipTests` skips the front end's tests too.
Behind a TLS-intercepting proxy the JVM may not trust `nodejs.org` (PKIX): set `node.download.root`, or put the Node archive into the plugin's cache
(`~/.m2/…/com/github/eirslett/node/<ver>/node-<ver>-<os>-<arch>.tar.gz`). TypeScript stays 5.x (peer of `typescript-eslint`, `openapi-typescript`).
Lit: `static properties` + class fields with `useDefineForClassFields: false`; do not name a member `nonce` or `remove` (they clash with `HTMLElement`/`Element`);
no inline styles (CSP) – constructable stylesheets, and CodeMirror gets the nonce.

## Running it
`java -jar testrunner-workbench-web/target/…-exec.jar --workspace=<dir>`, open the printed link. `npm run dev` in the UI module proxies `/api` to it.
