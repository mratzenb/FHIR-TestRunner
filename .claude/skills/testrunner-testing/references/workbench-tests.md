# Tests of the workbench

Services, web module, front end and browser. The workbench itself: skill `testrunner-workbench`.

## Classes and doubles

`testrunner-workbench`: `WorkbenchFixture` (temp workspace + `FakePackageServer` with the tests' own `example.ig`/`other.ig`
+ an env map), `Samples` (TestScripts and resources, R4 and R5) and one class per service, with `InMemoryFhirServer` as the
server under test. P2: `StubBackends` (a `ValidatorBackends` whose answers the test sets – routing, refusals, IGs),
`ValidatorsAttachTest` (the real attach adapter against the `FakeValidatorServer`), `TestScriptsTest`, `FixturesTest`,
`ExchangeGeneratorTest` (extends `GeneratorContractTest`), `DraftsTest`, `GenerationsTest` (with the generator API's
`FakeGenerator`: a test-jar of `testrunner-workbench-generator-api`, not of test-support – that module cannot see the core).
P3: `RunsTest` (a real run against `InMemoryFhirServer`; `new WorkbenchFixture(workspace, cache, backends, clock)` with a
clock that moves – a run's folder is named after its start; wait for the last event with a latch, block a request with a
latch in `beforeAnswer` to test one-at-a-time and cancel), `RunValidatorTest`, `YamlTest`. Pin suites to R4 in tests
(`new Suite("s1","s1","R4",…)`): AUTO picks the newest version a TestScript is valid in. `testrunner-workbench-web`:
`WebTestSupport` (shared `@SpringBootTest`, real HTTP, a raw socket for `Host`/`Origin`), `SecurityTest`, `ApiTest`,
`AuthoringApiTest`, `RunsApiTest` (P3: real HTTP, SSE, cancel, the report's frame policy, the effective configuration bound
by Spring's `Binder`), `OpenApiContractTest`, `StartupTest`, `WorkbenchArchitectureTest`. `testrunner-workbench-ui`: Vitest
(jsdom). `NoParticularIgTest` in both Java modules fails if anything that ships names AT Core.

## Services, web and front end: what to know

* Services: `WorkbenchFixture` (temp workspace, `FakePackageServer` with two IGs of the tests' own – **none is AT Core**, an
  env map), `Samples` (TestScripts/resources R4+R5), one test class per service (P2: `ValidatorsTest`,
  `ValidatorsAttachTest`, `TestScriptsTest`, `FixturesTest`, `ExchangeGeneratorTest` (extends the contract kit),
  `DraftsTest`, `GenerationsTest`); `Workspace.root()` is the real path – on macOS `/var` vs `/private/var`, compare against
  `fixture.workbench.workspace().root()`; `NoParticularIgTest` scans `src/main` for AT Core names (also in the web module).
* Web: `AuthoringApiTest` (P2, real HTTP: add → check → validate → fixtures → generate → draft → save, SSE events),
  `WebTestSupport` (`@SpringBootTest` on a random port, one shared context; `LocalServerPort` is
  `org.springframework.boot.test.web.server`), real HTTP with the cookie, and **`raw(...)` on a socket** for `Host`/`Origin`
  (the JDK client refuses `Host`). A raw request with `Content-Length` must send its body, else the server waits for it
  (minutes). `SpringApplicationBuilder.properties(...)` are *default* properties – use arguments to override
  `application.yml`. A test-scoped dependency in the web POM **overrides** a compile dependency that arrives transitively (it
  once dropped `jackson-dataformat-yaml` from the exec jar while all tests passed): smoke-test the exec jar after changing
  dependencies.
* Front end P2: routes `#/validators` and `#/author/<suite>/<testscripts|fixtures|drafts|generate>/<draftId>`; the generator
  form is drawn from the declared options (`lib/options`), a generation is followed by `lib/follow` (`EventSource`, polling
  fallback, injectable in tests), file names are checked client-side with the rules of ADR-0031 (`lib/names`) and again by
  the server; `wb-editor` has `markers` (line findings). A suite outside the workspace has `SuiteView.writable = false`:
  every writing control is **disabled with its reason**, not hidden (`READ_ONLY_REASON`, `readOnlyNote()` in `ui/common.ts`);
  the server still refuses a write (`path-outside-workspace`), `GET /drafts?suite=` filters on the server.
  `ValidateExchange.validatorId`/`version` are not offered in the Explore form.
* Front end: Vitest + jsdom (`test/`), CodeMirror stood in for by `vi.mock('../src/ui/editor')`; the logic in `src/lib` is
  pure. The whole in a real browser is `testrunner-workbench-e2e` (Playwright for Java, in every build, tests on request,
  ADR-0039; below): the flows of the pages (`RunsIT` for P3; `SeveralServersIT`, `GenerateFromCapabilityIT`,
  `StructuredEditIT` for P4), every one also a test of the CSP. Skipped in the default `verify` (built, not run); run it
  after a change of a screen (`-Pe2e`). The classes and elements of the components are its hooks – a renamed class means a
  test to follow.

## Browser tests

Playwright **for Java**; the app runs in the test's JVM (`RunningWorkbench.get()`: free port, temp workspace,
`InMemoryFhirServer` with `Patient/pat-1`, `FakePackageServer`, `FakeValidatorServer` on demand); a test extends
`BrowserTest` (fresh context, page, `workbench`; no cookie until `open()` uses the link). What must exist beforehand is made
through `workbench.api(...)`/`suite(...)`/`server(...)`, the flow through the page, the outcome read from page **and disk**.
Rules learned: assert with `PlaywrightAssertions.assertThat(locator)` (retries; `innerText()` after a click is a race); no
sleeps; CSS selectors pierce open shadow roots, but a selector on an outer component also matches the editor beside it –
scope (`wb-testscripts section`), `.first()` for the two `wb-problem`; `getByLabel` does not work because labels are not
associated with fields (`BrowserTest.field(form, "Label")` takes the input after the label); `window.confirm` is accepted by
the base class (`dialogs`); the CSP does not stop `new Function` run through `page.evaluate` (CDP) – test an inline
`<script>` or `onclick` instead; a test that provokes a violation calls `takeViolations()`; a sandboxed `<iframe>` (the
report) refuses the harness's init script: acknowledge exactly that with `takeViolations()` and never use a locator inside it
(see `RunsIT`); the opt-in is an `ExecutionCondition` in the base class's extension – `@EnabledIf` on an abstract base class
is *not* seen by its subclasses (the tests silently ran without the flag); names are `RunningWorkbench.unique(...)`. The fake
validator says valid to everything without its marker, so the negative control of an attached fake is *NOT READY* – that is
what `ValidatorsIT` asserts.

`WorkbenchDocsIT` (same module) is **not a product test**: it makes the screenshots of `docs/wiki/workbench.md` against a
workbench that is already running (`WORKBENCH_DOCS_LINK`, `WORKBENCH_DOCS_OUT`; skipped otherwise) – run it with
`workbench-demo/screenshots.sh`; its steps are independent tests but the later ones need what earlier ones made (the bound
IG, the generated TestScript), so run the class whole on a fresh workspace copy. Playwright's own assertion timeout is
separate from the context's: the class sets `PlaywrightAssertions.setDefaultAssertionTimeout` because a real validator starts
on first use.
