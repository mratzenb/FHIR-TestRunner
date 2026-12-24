---
name: testrunner-workbench
description: The workbench of the FHIR TestScript Runner (TestRunnerOnJava, ADR-0028 to ADR-0038, phases P1 Explore, P2 Author, P3 Run and P4 More) – the modules testrunner-workbench (services), testrunner-workbench-generator-api (generator contract + test kit), testrunner-workbench-web (REST, security, exec jar) and testrunner-workbench-ui (npm project), the workspace file workbench.yml, server profiles with credentials as references, IG entries and suites, the explorer (request, evaluation, assertion preview), authoring (TestScripts, fixtures, validators, profile coverage, generation from an exchange and from a CapabilityStatement, structured editing, several servers by destination, drafts), the API contract openapi.yaml, the security rules and how they are tested, and the front-end build. Use when touching any of the workbench modules, its API or its security, adding a route or a screen, or running the workbench.
---

# Workbench (ADR-0028 … 0040; P0 foundations, P1 Explore, P2 Author, P3 Run and P4 More are implemented)

A local web application: **explore** a server (request, exchange, evaluate FHIRPath/JSONPath/XPath as you type, preview an
assertion), **configure** servers, IG entries and suites, **author** (add, edit, check, validate TestScripts and fixtures, generate from an exchange or a CapabilityStatement, edit operations and assertions as forms, drafts), **run** (preview, run or check, cancel, live events, history, result, exchanges, report, effective configuration). P4 added the structured editor, the CapabilityStatement generator, the servers-by-destination mapping and an image (ADR-0040). One engine – the
workbench calls `FhirHttpClient`, `ExpressionEvaluator`, the version's `readTestScript`, `AssertionPreview`, `ImplementationGuides`;
it reimplements nothing. Wiki: `docs/wiki/modules/testrunner-workbench*.md`.

## Modules and layering
| Module | Package | Rule |
|---|---|---|
| `testrunner-workbench-generator-api` | `workbench.generator` | the generator SPI + the contract kit (test-jar); depends on core only, knows nothing of services/Spring/web – an adapter of another library depends on this and nothing else of the workbench |
| `testrunner-workbench` | `workbench.{common,workspace,server,ig,suite,explore,validate,author,generate,run}` + `Workbench`, `WorkbenchConfig` | no Spring, no servlet, no HAPI, **core API only** (+ `ProfileValidators`, `ValidatorAttachedProfileValidator` of `validation.cli`, used in `ValidatorBackends` only); results are immutable records; no static state |
| `testrunner-workbench-web` | `workbench.web.{api,security,ui}` | the only place of Spring MVC/servlet; controllers call services and map, hold no rule, touch neither the core nor the store |
| `testrunner-workbench-ui` | npm project, no Java | TypeScript, Lit, CodeMirror 6, Vite; contract = `openapi.yaml` |

Package dependencies are acyclic: `workspace` (store and the **persisted records** `ServerProfile`, `IgEntry`, `Suite`, …) ← `ig`,
`suite` ← `server` (its *Check* uses suites and IGs) ← `explore`; `suite` ← `validate` ← `author` ← `generate` (which also uses `explore`); `run` on top of `suite`, `server`, `ig`, `validate`, `explore`. The IG service is `IgEntries` (`core.ig.ImplementationGuides` is the
core's). `WorkbenchArchitectureTest` (in the web module) enforces it, plus nullness of every public type and "nothing of the old modules knows the
workbench". The core API list is **repeated** there (and in `testrunner-app`'s `ArchitectureTest`); a new core type used from outside
goes into both.

## Authoring (P2: ADR-0034, 0035, 0036, 0037, 0038)
* **One gate for everything that enters a suite** (`TestScriptChecker`): *read* (version reader; `Inspection.readWarnings`) → *check* (`core.engine.TestScriptInspector`:
  the runner's own `TestScriptChecks` + fixture resolution, **all** problems, each with its place) → *validate* (`Validators`) → *profile coverage* (`ProfileCoverage`, never blocks).
  Does not read / fails the check / validator says `invalid` ⇒ `check-failed` (422) and **nothing is written**; `not-validated` is written and shown. Tests pin suites to **R4**
  (AUTO detection takes the newest version a TestScript is valid in; an R4 `profile` Reference object forces R4, `stopTestOnFail` forces R5).
* **`SuiteFiles` is the only writer**: a name is a plain name (`ArtifactNames`: no folder part, `.json|.xml`, ≤120), atomic temp+move, `NOFOLLOW_LINKS`, an existing file only replaced when
  the request names it (`replace`), `requireWritable` refuses a suite outside the workspace (read-only) *before* any other problem is reported. Never concatenate a name to a path
  anywhere else.
* **Validators** (`Validators`, `ValidatorBackends`): workspace profiles are **attach only** (`validators` section; loopback unless `allowRemote`), the managed validator is the implicit
  `managed` from `workbench.validation.validator-jar`. A request is a run's (`ValidationRequest(body, version, profile, suite Profiles dir, IG sources)`, IG source = `name#resolvedVersion` or an
  absolute path; resolved once per 30 s in `Suites.use`). Routing: attached validators of the version, then managed; **the adapter's own refusal is the reason shown** (never fewer
  definitions than the suite has). A profile no suite IG defines (and not `http://hl7.org/fhir/`) ⇒ *not validated* without calling the validator. **Negative control**
  (`POST /validators/{id}/check`): valid for a TestScript with `url`/`name`/`status`, invalid without `name`/`status`, else *not ready*. Tests: `ValidatorsTest` (stub `StubBackends`),
  `ValidatorsAttachTest` (real adapter vs `FakeValidatorServer`).
* **Fixtures** (`Fixtures`, `FixtureMark` in section `fixtures` of `workbench.yml`): list = who uses each file (inspector), claimed profiles, problems; check = one validation per claimed profile
  with the suite's IGs, read with the **expectation** (`valid`/`invalid` + reason; `invalid` inverts: invalid is as meant, valid is a non-blocking finding); delete of a used fixture is a
  `conflict` unless `force`. A JSON array (JSON Patch) is listed, not validated, no error.
* **Generation** (`Generators`, `Generations`, `Drafts`, `ExchangeGenerator`, `Suggestions`): generators = own + `ServiceLoader` adapters; not-local ones are off until
  `workbench.generators.<id>.enabled=true`. `Generations`: one at a time (`generation-active` 409), thread of its own, time limit, limits on artifacts, events with a sequence number
  (replay; SSE at `/generations/{id}/events`), `cancel`; a result that contains the value of a credential is thrown away. A draft is **text** in `<workspace>/.workbench/drafts/<id>/`
  (`Test_Scripts/`, `Example_Instances/`, `draft.json`); *save* re-checks every artifact, refuses the whole result on one failure or an unnamed overwrite, writes fixtures first.
  The generator `exchange` takes one exchange, Only the status assertion is ticked by default; every suggestion carries its `AssertionPreview` verdict.
* **A new generator or adapter**: implement `Generator`, extend `GeneratorContractTest` (it already caught a generator ignoring `maxArtifacts`), declare options (the form is generic).
  `FakeGenerator` (generator-api test-jar) is the double of `GenerationsTest`/`DraftsTest`.
* **Core additions** you may meet: `TestScriptInspector`, `ValidationResult.Issue.line/col`, `ExampleInstanceResolver.locate/files`, `ExecutionFactory.builtInNames`.

## Runs (P3: ADR-0028 update, 0030, 0031, 0032, 0036)
* **`Runs` is the runner's run**: `TestRunner.run` (or `check`, `mode: check`: nothing sent, no server needed, folder `check_<time>`) with a `RunControl`, on a thread of its own, one run at a time (`run-active` 409). `start` returns when the runner
  has *started* (the answer has the id = the folder name, `run_2026-12-23_22-51-18-579`) or refused the configuration (`validation`, with the problems). Per run: a `TestRunner` with the run's own `RunListener` + the application's (the web module hands in the Spring context's `RunListener`
  beans: that is how `RunLogFileListener` writes `testrunner.log`; the services stay free of Spring/Logback) + `Validators.forRun()` (the runner's `ProfileValidator` port routed as authoring is: attached validators of the version, then the managed one; no answer = `ValidatorUnavailableException`
  with every reason = an *error* of that assertion, never a pass).
* **`RunConfigurations.plan(StartRun)`** builds the `RunConfiguration` from the profiles: suites (`Suites.use`: IGs as `name#version` found), the server (the request's, else the suite's; one server for all suites = `fhir-server`, else per suite), `reporting.output-dir = <workspace>/runs`,
  all five formats, `config.http()`/`packages()`/`redactHeaders()`, options → `ExecutionConfig`, `StartRun.testScripts/tests` → `SelectConfig`. Problems come in the words of the workbench *before* anything starts; `Runs.preview` shows them plus `TestRunner.list` (the TestScripts in order), warnings (no validator), missing
  environment variables and the effective configuration. **Built twice from one path**: with real values (to run) and with every variable left as `${NAME}` (to render) – so a secret cannot reach `effective-config.yml`. `StartRun.secrets` (name → value) wins over the environment for that run, is write-only, `toString` names only the keys.
* **`EffectiveConfig` + `Yaml`** write `effective-config.yml` (the `testrunner.*` tree; every string JSON-quoted so text is never structure; comments per IG: asked as … resolved to …; notes when several validators were routed). Pinned by `RunsApiTest` (bound back with Spring's `Binder`, `problems()` empty).
* **Events** (`RunEvent`, flat, `sequence` = SSE id, counters on every event): `run-started`, `testscript-started`, `action-finished`, `testscript-finished`, and one that ends the stream: `run-finished` / `run-stopped` (cancelled) / `run-failed`. Kept in memory for the last ten runs, delivered by **one dispatcher thread** in order (a slow client never
  holds a TestScript back); `subscribe(id, afterSequence, consumer)`. Cancel = state `stopping` until the run ends. A run of an earlier start has no events: the folder is the record.
* **History = the folders of `runs/`** (`RunFolders`): `result.json` is read back into the runner's `RunResult`, so a CLI run and a workbench run are shown by one mapping (`RunViews`); a folder without a result is `incomplete`. A run id must match `(run|check)_<yyyy-MM-dd_HH-mm-ss-SSS>`, a link is not followed (`NOFOLLOW_LINKS`), an exchange is found by `REQ-<digits>` via `RunExchanges`.
* **The report** (`GET /runs/{id}/report`) is the one response that may be framed – by this origin: `SecurityFilter` gives it `frame-ancestors 'self'` + `SAMEORIGIN` (one policy, tested); the UI shows it in `<iframe sandbox="">`.
* **Web:** `RunsController` (`/runs/preview`, `/runs`, `/runs/{id}[/cancel|/events|/exchanges/{requestId}|/report|/effective-config|/log]`); `OpenApiContractTest` names `RunEvent` once (an SSE handler returns an emitter).
* **Tests:** `RunsTest` (needs a **moving clock**: `new WorkbenchFixture(workspace, cache, backends, clock)` – the folder is named after the start; latches in `InMemoryFhirServer.beforeAnswer`, never sleeps), `RunValidatorTest`, `YamlTest`, `RunsApiTest`, front end `runs-*.test.ts`, browser `RunsIT`.

## More (P4: ADR-0028 update, 0019, 0033, 0034, 0037)
**No module was added** (the same reasoning as P3): a generator, an editor service and a field of the suite change with the services around them.
* **Servers by destination** (ADR-0019): `Suite.fhirServers` (`Map<Integer,String>`, destination → server id; a 6-arg convenience constructor exists, the canonical one is what Jackson uses). `Suites.normalize` checks the
  index (1..`MAX_DESTINATION` = 20) and that the server exists; `usingServer` and the server's delete conflict include mapped servers. `RunConfigurations` hands the map to `SuiteConfig.fhirServers`
  (real *and* shown; **no mapping in check mode**), a run-wide server does not replace a mapping (warning). `TestScript.destinationIndexes()` (core) is the one source of a TestScript's indexes
  (`Destinations.indexes` delegates); `TestRunner.Listed.destinations()` feeds `ListedTestScript`/`PlannedSuite.destinations` (+`PlannedDestination`). Semantics: one index → mapped server, else suite/run server; several
  indexes → all mapped, no fallback; an **unmapped destination is a preview warning**, not a problem (`Runs`, run mode only). `EffectiveConfig` writes `fhir-servers`. **Spring's YAML loader throws a
  `ClassCastException` on a numeric map key**: write `"1": server` (docs, `config/dev-all.yml`); `Yaml` quotes every key that does not start with a letter or is a YAML 1.1 reserved word. UI: `lib/destinations.ts`,
  the form section *Servers by destination* in `ui/suites.ts`. Tests: `SeveralServersRunsTest`, `SuitesTest`, `TestScriptsTest`, `YamlTest`, `RunsApiTest` (bound back with `Binder`), core `SelectionTest`/`RunCommandTest`, `SeveralServersIT`.
* **`CapabilityGenerator`** (`generate`, id `capability`, options `resourceTypes`, `writes`): `TargetSpec.text` (+ `Target.capabilityStatement(text)` in generator-api) is the pasted statement; `Generations.capabilityStatement(spec)`
  takes the text *or the response body of one exchange*, **never a URL** (the workbench fetches nothing for a generation). One TestScript for each declared type + one for the server; tests per declared interaction (read, vread,
  update, history-instance, search-type, history-type, create-and-delete); fixtures are the suite's `Type-id.json` Example Instances (`example` autocreate/autodelete, `new`); responses are checked with `responseCode` `IN` `200,204`;
  what is skipped is in the notes; the statement's URL is never copied. Held by `CapabilityGeneratorTest` (extends `GeneratorContractTest`, which now stubs the Example Instances named in `request.existingNames()`),
  `CapabilityRunTest` (the output runs green against `InMemoryFhirServer`) and `GenerateFromCapabilityIT`. `core.content.FhirElement` is in the core API list of both ArchUnit tests for it.
* **Structured editor** (`author.TestScriptStructure`; records `Structure*`, top-level so that `OpenApiContractTest` schema names stay unique): `describe(suite, StructureRequest)` returns the parts (setup, test[i], teardown) with
  their actions as fields; `StructureEdit`s are `set|clear|add-action|remove-action|move-action|add-test|remove-test|move-test` **by a strictly validated element path** (`setup`, `teardown`, `test[i]`, `…action[j]`),
  applied together or not at all to the JSON text (two-space indent, key order and unknown elements kept; new actions get `warningOnly:false` / `encodeRequestUrl:true`; an operation `type` is the Coding of
  `…/CodeSystem/testscript-operation-codes`). **JSON only**: XML ⇒ `editable:false` with the reason. `schema(version)` = `core.engine.ActionVocabulary` (checks → `CheckKind`, operations → `OperationKind`, derived from
  `ActionRules`) + static metadata, **pinned against the R4 and R5 readers by `TestScriptStructureTest`** (R5 `assert.response` codes differ; `compareToSourceId` needs exactly one of expression/path, or none of the three).
  Web: `StructureController` (`POST /suites/{suite}/testscripts/structure`, `GET /testscript-schemas/{version}`; a controller may not import core types). UI: `ui/structure.ts` (`wb-structure`), `lib/structure.ts`, the *Text* /
  *Operations and assertions* toggle in `ui/testscript-edit.ts` (`.mode-text`, `.mode-structure`); a `structure-change` event feeds the text, so the check panel and the save are the text's. Tests:
  `ActionVocabularyTest`, `TestScriptStructureTest`, `AuthoringApiTest`, `structure-page.test.ts`, `structure-lib.test.ts`, `StructuredEditIT`.
* **Not done:** XML structured editing, forms for fixtures/variables/metadata, generation from a profile, generation from a URL.

## The workspace and its file
`<workspace>/.workbench/workbench.yml`, owned by `WorkbenchStore`: read afresh per operation, written atomically (temp + move), under a lock,
sections it does not know kept, entries rewritten from the records. Sections are `Section<T>` keys (`servers`, `igs`, `suites`, `validators`, `fixtures`); a service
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
* Services: `WorkbenchFixture` (temp workspace, `FakePackageServer` with two IGs of the tests' own – **none is AT Core**, an env map), `Samples` (TestScripts/resources R4+R5),
  one test class per service (P2: `ValidatorsTest`, `ValidatorsAttachTest`, `TestScriptsTest`, `FixturesTest`, `ExchangeGeneratorTest` (extends the contract kit), `DraftsTest`, `GenerationsTest`);
  `Workspace.root()` is the real path – on macOS `/var` vs `/private/var`, compare against `fixture.workbench.workspace().root()`; `NoParticularIgTest` scans `src/main` for AT Core names (also in the web module).
* Web: `AuthoringApiTest` (P2, real HTTP: add → check → validate → fixtures → generate → draft → save, SSE events), `WebTestSupport` (`@SpringBootTest` on a random port, one shared context; `LocalServerPort` is `org.springframework.boot.test.web.server`),
  real HTTP with the cookie, and **`raw(...)` on a socket** for `Host`/`Origin` (the JDK client refuses `Host`). A raw request with `Content-Length`
  must send its body, else the server waits for it (minutes). `ApplicationBuilder.properties(...)` are *default* properties – use arguments to
  override `application.yml`. A test-scoped dependency in the web POM **overrides** a compile dependency that arrives transitively (it once
  dropped `jackson-dataformat-yaml` from the exec jar while all tests passed): smoke-test the exec jar after changing dependencies.
* Front end P2: routes `#/validators` and `#/author/<suite>/<testscripts|fixtures|drafts|generate>/<draftId>`; the generator form is drawn from the declared options (`lib/options`), a
  generation is followed by `lib/follow` (`EventSource`, polling fallback, injectable in tests), file names are checked client-side with the rules of ADR-0031 (`lib/names`) and again by the server;
  `wb-editor` has `markers` (line findings). A suite outside the workspace has `SuiteView.writable = false`: every writing control is **disabled with its reason**, not hidden (`READ_ONLY_REASON`,
  `readOnlyNote()` in `ui/common.ts`); the server still refuses a write (`path-outside-workspace`), `GET /drafts?suite=` filters on the server. `ValidateExchange.validatorId`/`version` are not offered in the Explore form.
* Front end: Vitest + jsdom (`test/`), CodeMirror stood in for by `vi.mock('../src/ui/editor')`; the logic in `src/lib` is pure.
  The whole in a real browser is `testrunner-workbench-e2e` (Playwright for Java, in every build, tests on request, ADR-0039; skill `testrunner-testing` › *Browser tests*): the flows of the pages (`RunsIT` for P3; `SeveralServersIT`, `GenerateFromCapabilityIT`, `StructuredEditIT` for P4), every one also a test of the CSP.
  Skipped in the default `verify` (built, not run); run it after a change of a screen (`-Pe2e`). The classes and elements of the components are its hooks – a renamed class means a test to follow.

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
**In a container (ADR-0040):** `docker compose up` in `workbench-demo/` (HAPI R4+R5 with AT Core, the demo image, `127.0.0.1:8100` only; the link is in the log; about 6 GB for the Docker VM). Images `ghcr.io/mratzenb/fhir-testrunner-workbench[:X.Y.Z[-validator]]`, built from `testrunner-workbench-web/Dockerfile`; the launcher `docker/workbench` makes a random token, sets `SERVER_ADDRESS=0.0.0.0` and `WORKBENCH_ALLOW_REMOTE=true`, maps `VALIDATOR_JAR`, and fills an empty workspace from `WORKBENCH_SEED`. The security check is satisfied, not changed. In a container `localhost` is the container: the demo seed (`workbench-demo/workspace/.workbench/workbench.yml`) names `http://hapi:8080/fhir` and `http://hapi-r5:8080/fhir`, and `DemoWorkspaceSeedTest` keeps it equal to the root `.workbench/workbench.yml` apart from `baseUrl`. Commands: `testrunner-build-and-run`.

**The demo** (workshop, AT Core R4 + R5 against HAPI): `workbench-demo/demo.sh hapi|workbench|down|check` – the lab's compose file (R4 :8090, R5 :8091), the **repository root as workspace** with a versioned `.workbench/workbench.yml` (servers `hapi-r4`/`hapi-r5`, suites `at-core-r4`, `at-core-r5`, empty `workshop-r4`, the published AT Core 2.0.0 packages as unbound IG entries; `runs/`, `.workbench/explore|drafts` are git-ignored), the page `docs/wiki/workbench.md` (tour, 22 screenshots in `docs/wiki/images/workbench/`, workshop script), `workbench-demo/screenshots.sh` (fresh HAPI + a copy of the workspace at `/tmp/workshop` + the workbench + `WorkbenchDocsIT`; `MVN=` if `mvn` is not on the PATH). The repository's TestScripts use the AT Core **2.1.0** canonicals, which each suite's own `Profiles/` folder defines – the published 2.0.0 package has others (so it is *not* bound by default); select `*Create, *Update` for a green run, `*Negative*` for the negative control (red on purpose). A bash script started from zsh does not see zsh functions (`mvn`, `java25` on this machine).

`java -jar testrunner-workbench-web/target/…-exec.jar --workspace=<dir>`, open the printed link. `npm run dev` in the UI module proxies `/api` to it.
