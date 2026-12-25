# Changes

Changes that alter what an existing TestScript does or how the runner is used. The details are in the linked
documents; the [review of 2026-11](docs/wiki/review-2026-11.md) has the plan behind the first of them.

## Unreleased (0.1.0-SNAPSHOT)

### Changed – may change results

* **Assertions compare values by their type** (M5.2). A value found by an `expression` keeps its FHIRPath type, and
  the expected value is read as that type ([architecture.md › Execution semantics](docs/architecture.md#execution-semantics)):
  * Numbers by value: `1.0` equals `1.00`.
  * Dates and times as points in time: `2026-01-01T10:00:00+01:00` equals `2026-01-01T09:00:00Z`;
    `greaterThan`/`lessThan` order them in time, not as text.
  * Values that cannot be compared – dates of different precision (`2026-01` and `2026-01-15`), a dateTime with and
    one without offset, a number and a text that is none – now **fail** with the reason. Before, they were compared
    as text, which could pass or fail by accident.
  * A `path` or a header value stays text for `equals`, `in` and `contains`; `greaterThan` and `lessThan` order two
    numbers or two dates as such, and only other text lexicographically.

  A TestScript that relied on text equality of an `expression` value, e.g. `equals "1.0"` to tell `1.0` from `1`,
  passes now where it failed before. Compare the text with `path` instead, or with
  `expression: "Observation.value.value.toString()"`.

* **An assertion whose comparison value is missing is an `error`.** If `compareToSourceExpression` or
  `compareToSourcePath` finds nothing and the operator compares with a value, the assertion cannot be evaluated: it is an
  `error` naming the expression and its source, and the phase stops. Before, it depended on operator and type: a `fail`, a
  `pass` (`notEquals`), or an unexpected error that ended the whole TestScript.

* **`http.request-timeout` covers the whole exchange**, up to the last byte of the response, no longer only the wait for its
  headers. A response that takes longer in total is an `error` now; raise the timeout if a server sends large responses
  slowly. The same holds for `validation.timeout` with a validator server and for `workbench.http.request-timeout`.

* `TestScript.id` of the model is the logical id (`testscript-patient-create`), not `TestScript/testscript-patient-create`
  as read from a file before. It only names a TestScript in reports that have no name and no title.

* **Every missing fixture resource is reported at once.** A run and `--check` stopped at the first one. The *Load* error lists
  all of them now, together with the other problems of the TestScript, also those of its own validation. The tests
  of the TestScript are in the report as `skip`, as with every other problem found before sending.
* **Every problem found before sending is a message of its own**: a line in `summary.txt`, an item in `report.html` and in the
  workbench. They were joined to one long text that began with `TestScript is not valid:`. In `junit.xml` the first one is the
  `message`, the others are the content.
* **`result.json`: a message of a phase is an object** with `text`, `warning`, `requestId` and `fixture`, no longer a text with
  `WARNING:` in front. What an action says is only with the action, not in `messages` too
  ([logging](docs/logging.md#the-json-report)). In code, `PhaseResult.messages()` are `PhaseMessage`s; `PhaseResult.texts()` has
  all of it as lines. The workbench still reads runs of an older version. In `report.html` and the FHIR TestReport such a
  message leads to its request.

### Added

* **An introduction to testing for people who know FHIR**: [Testing a FHIR server](docs/wiki/fhir-testing.md) explains a TestScript on one
  small example and ends in an exercise. The demo workspace has the suite `first-failure` for it, with a fixture and an assertion that are
  wrong on purpose. The workshop of [the tour](docs/wiki/workbench.md#a-workshop-in-90-minutes) starts with it.
* **The workbench demo runs without the internet** once its images are pulled ([ADR-0040](docs/adr/0040-workbench-container-image.md#update-2026-12-25-the-demo-works-offline)):
  the demo image holds the FHIR packages of the validator for R4 and R5 and the published AT Core packages. The compose file has no volume `fhir-packages` any more; one of an
  earlier start can be deleted with `docker volume rm workbench-demo_fhir-packages`.
* **Workbench: the result of a run in colours.** The states and the numbers are green for a pass, red for a fail or an error, grey for a skip.
* **Workbench: more room between the parts of a page.** Buttons, editors, tables and foldable parts of a card no longer touch each other.
* **Workbench: from a fixture that could not be created to its file.** The message on the page *Runs* opens the exchange, and now
  also the fixture in *Author*. The address `#/author/<suite>/fixtures/<file>` opens a fixture.
* **The workbench, phase P4: More** ([ADR-0028](docs/adr/0028-workbench-vision-and-scope.md); no module is added – the generator and the editor belong with the services they extend – and
  the CLI and its images change only in what the points *For the runner* and *Fixed* say):
  * **Several servers in a suite** ([ADR-0019](docs/adr/0019-several-servers.md)): a suite maps the destinations of its TestScripts to servers (`fhirServers` in `workbench.yml` – the form
    *Servers by destination*, the table of suites, the preview *Destinations*, and a note in the list of TestScripts that one addresses more than one server). A TestScript with one destination goes to the
    server mapped to it, else to the server of the suite or of the run; a TestScript with several needs every one of them mapped. The mapping reaches `effective-config.yml`, so
    `java -jar testrunner-app.jar --config=…/effective-config.yml` repeats the run; an unmapped destination of a selected TestScript is a warning of the preview, not a silent default. A server that is
    mapped is in use: it cannot be deleted from under a suite.
  * **Generate from a CapabilityStatement**: the new generator `capability` (options `resourceTypes` and `writes`) takes the pasted statement – or the response of an exchange of the explorer,
    never a URL – and writes one TestScript for each declared resource type and one for the server: read, vread, update, history, search and create-and-delete for the interactions it declares, with the
    suite's own Example Instances as fixtures (`Type-id.json`). What it skipped, and why, is in the notes of the draft; the URL of the statement is never copied. Its TestScripts run green against
    the in-memory server of the tests.
  * **Operations and assertions as forms**: the editor of a TestScript has a second view next to the text. Each action of the Setup, the tests and the Teardown is a form drawn from a schema
    that the server gives for the FHIR version (`GET /testscript-schemas/{version}`, pinned by tests to what the R4 and R5 readers read – R5 has other response codes than R4); a change is an edit
    *by the path of an element* (`POST /suites/{suite}/testscripts/structure`), applied to the JSON text, so what the runner ignores stays in the file; the result is checked as the text is. Assertions say
    when a check is one the runner does not support. A TestScript in XML is edited as text, and the view says so.
  * **`Target.text` / `TargetSpec.text`** is the text of a statement in the target of a generation, which was a known mismatch since P2 ([ADR-0030](docs/adr/0030-workbench-api-and-live-events.md)); the contract
    test kit of the generator API stubs the suite's Example Instances the request names.
  * **The workbench in a container** ([ADR-0040](docs/adr/0040-workbench-container-image.md)): images `ghcr.io/mratzenb/fhir-testrunner-workbench` (`X.Y.Z`, and `-validator` with the HL7 validator; a launcher that starts
    with a random access token on `0.0.0.0`, the port published on the host's loopback only) and a demo image; `docker compose up` of `workbench-demo/docker-compose.yml` starts HAPI FHIR R4 and R5 with AT Core and the
    workbench – Docker is all a participant needs. `image.yml` builds and smoke-tests `{runner, workbench} × {slim, validator}` and the demo; the validator pin is compared in both Dockerfiles. The security rules
    are unchanged: the check that refuses a non-loopback address is satisfied, not bypassed. Not run on GitHub yet: the arm64 build, `demo-publish` and the push to GHCR.
  * **For the runner**: `TestScript.destinationIndexes()` and `TestRunner.Listed.destinations()` say which servers a TestScript addresses; `run --list` prints "addresses N servers (destinations 1, 2)" when it is more
    than one. `ActionVocabulary` (new, `core.engine`) names the checks and operations the runner supports – one source for the runner's own rules and the editor.
  * **Fixed:** numeric keys of `fhir-servers` (`1: …`) made Spring's YAML loader throw a `ClassCastException`; the documented examples in [`config/dev-all.yml`](config/dev-all.yml) and
    [configuration](docs/configuration.md) quote them (`"1": …`), and the writer of the effective configuration does.
  * Browser tests: `SeveralServersIT`, `GenerateFromCapabilityIT`, `StructuredEditIT`.

* **A workbench demo with HAPI FHIR R4 and R5 and the AT Core profiles, and a guided tour with screenshots** ([docs/wiki/workbench.md](docs/wiki/workbench.md)): `.workbench/workbench.yml` (servers `hapi-r4` and `hapi-r5` of the
  [server lab](docs/wiki/server-lab.md), the suites `at-core-r4`, `at-core-r5` and an empty `workshop-r4`, the published AT Core 2.0.0 packages as IG entries), `workbench-demo/demo.sh` (starts HAPI and the workbench, `check` says what is missing), the page with 22
  screenshots and the script of a 75-minute workshop, `workbench-demo/screenshots.sh` and `WorkbenchDocsIT` that make the pictures again from a clean start, and the command line configurations
  [`config/lab.yml`](config/lab.yml) and [`config/lab-negative-control.yml`](config/lab-negative-control.yml) for the same servers.
  * The effective configuration of a run whose suites go to different servers no longer has an empty top-level `fhir-server`.
* **The workbench, phase P3: Run** ([ADR-0028](docs/adr/0028-workbench-vision-and-scope.md); no module is added – the package `workbench.run` of
  `testrunner-workbench` was planned from the start – and the CLI and its images change in nothing):
  * **Run, check and cancel from the browser**: the runner's own `TestRunner.run` or `check` with a `RunControl`, one run at a time (`409 run-active`), live
    progress as server-sent events (`run-started`, `testscript-started`, `action-finished`, `testscript-finished`, then `run-finished`, `run-stopped` or
    `run-failed`; reconnecting by `Last-Event-ID`), selection by globs as `--testscript` and `--test` ([ADR-0014](docs/adr/0014-author-workflow.md)), limits and
    fail-fast ([ADR-0013](docs/adr/0013-run-control.md)).
  * **A preview before anything starts** (`POST /runs/preview`): the problems that would keep the run from starting (an IG that cannot be resolved, a suite without a server, a
    variable that is not set), the TestScripts in order, what validating costs, and the configuration the run would write. A value for a missing variable can be given **for this run only**: kept in
    memory, never written.
  * **Every run writes its configuration**: `runs/run_<time>/effective-config.yml`, credentials as `${NAME}`, the IGs of each suite as `name#version` with the version found and a comment on what they
    were asked as ([ADR-0032](docs/adr/0032-workspace-and-server-configuration.md), [ADR-0036](docs/adr/0036-implementation-guides-and-profiles-in-the-workbench.md));
    `java -jar testrunner-app.jar --config=…/effective-config.yml` repeats the run – a test binds the file to the same `RunConfiguration` with Spring's `Binder`.
  * **History is the folders of `runs/`**, whoever made them: a run of the command line shows up, a run of the workbench opens after a restart. The result, **every exchange by request id**, `report.html`
    (in a sandboxed frame, served with a policy that lets this application frame it and nothing else – [ADR-0031](docs/adr/0031-workbench-security.md)), the effective configuration and `testrunner.log` are read
    through the API; the page *Runs* shows them.
  * `Validators.forRun()`: the runner's `ProfileValidator` port routed as authoring is (attached validators of the version, then the managed one) – a request nobody can answer is an error of that
    assertion, never a pass.
* **The workbench, phase P2: Author** ([ADR-0028](docs/adr/0028-workbench-vision-and-scope.md), fixture management in
  [ADR-0038](docs/adr/0038-fixture-management-in-the-workbench.md); one new module, the CLI and its images stay as they are):
  * **Add, edit, check, validate and delete TestScripts** of a suite: every text that enters a suite passes the same gates – read by
    the FHIR version's reader, the checks a run applies before it sends (all problems at once, each with its place), the validator
    (`valid`, `invalid`, or *not validated* with the reason) and the profile coverage (is a declared profile defined by the suite's IGs?).
    Nothing is written when a gate fails; names are plain file names, writes are atomic, links are not followed, a suite outside the
    workspace is read-only ([ADR-0031](docs/adr/0031-workbench-security.md)).
  * **Validators**: attached validator profiles in the workspace and the managed validator, routed by FHIR version and the suite's IGs;
    a **negative control** proves that a validator reports a TestScript that is not valid; `ValidationResult.Issue` carries `line` and `col`
    ([ADR-0035](docs/adr/0035-validating-testscripts-with-a-local-validator.md)). An exchange of the explorer can be validated.
  * **Fixtures**: the list of `Example_Instances/` with who uses each file, the profiles it claims, validation against those profiles with the
    suite's IGs, and an expectation kept in the workspace for fixtures that are meant to be invalid; delete says who is affected.
  * **Generate from an exchange** with the assertions the author ticks, each with a preview of what the runner would decide; a result is a
    **draft** (`<workspace>/.workbench/drafts/`) that is checked again and saved to the suite as a whole, fixtures first.
  * **`testrunner-workbench-generator-api`** (new module): the contract of a generator ([ADR-0037](docs/adr/0037-external-generators.md)) –
    fixtures, text results, long-running generations with progress and cancel – with a **contract test kit** and a fake generator in its
    test-jar, so a library of another project can be adapted without depending on the services. No adapter exists yet.
  * **API and front end** (a suite says whether it is `writable` – below the workspace – so the pages disable what would be refused): the routes under `/validators`, `/suites/{suite}/testscripts|fixtures`, `/generators`, `/generations` (server-sent
    events), `/drafts` and `/workspace/files`, in `openapi.yaml`; new pages *Author* and *Validators*, additions to *Explore*
    ([configuration](docs/configuration.md#workbench): `workbench.validation.*`, `workbench.generation.*`, `workbench.generators.<id>.*`).
  * **Browser tests** ([ADR-0039](docs/adr/0039-browser-tests-of-the-workbench.md)): the module `testrunner-workbench-e2e` drives the workbench in a real browser with Playwright for
    Java – the way in with the token, exploring a server, pasting, checking and saving a TestScript, fixtures, validators with their negative control, generating from an exchange to a saved
    TestScript, a read-only suite – and fails every test on a violation of the content security policy or an error of the page. The module is part of every build (and so of the IDE project, where a test can be run from; the Playwright
    driver is 230 MB, downloaded once) but its tests run only with the profile `-Pe2e`, `-Dworkbench.e2e=true` or `WORKBENCH_E2E=true`; run configurations for IDEA are in `.run/`, CI has its own job, `browser`.
    Nothing of the runner changes.
  * Core, additive: **`TestScriptInspector`** – what a run would say about a TestScript, without a run and without stopping at the first
    problem; `ExampleInstanceResolver.locate/files`.
* **The workbench, phase P1: Explore** ([ADR-0028](docs/adr/0028-workbench-vision-and-scope.md); three new modules, nothing
  of the runner or its images changes – the CLI and the container images get no web dependency):
  * **`testrunner-workbench`** (the services, no Spring, no HTTP server): servers, IG entries and suites of a *workspace*
    (`<workspace>/.workbench/workbench.yml`, plain YAML, written atomically, unknown sections kept) and the **explorer**: send a
    request to a configured server through the runner's own client and communication log, evaluate FHIRPath, JSONPath or XPath on
    the response as an assertion does (bounded: time limit, pool, result size; with notes for what the server lab found), and
    preview what the runner would decide about an assertion – read by the FHIR version's reader, decided by `AssertionPreview`.
    IG entries are resolved as a run does (`core.ig`), listed with the profiles they define and bound to suites; *Check* of a
    server reads its CapabilityStatement and sets what it declares against the IGs of the suites that use it
    ([ADR-0032](docs/adr/0032-workspace-and-server-configuration.md), [ADR-0036](docs/adr/0036-implementation-guides-and-profiles-in-the-workbench.md)).
  * **`testrunner-workbench-web`**: REST under `/api/v1` with problem details and an `openapi.yaml` that a test keeps in step with
    the controllers and the records, and the security of a local tool
    ([ADR-0031](docs/adr/0031-workbench-security.md)): loopback only (another address is refused at start), a token per start
    printed as a link, `Host` and `Origin` checked, a strict CSP with a nonce for `index.html`, requests only to configured servers
    by a path below the base (no redirect followed), credentials only as references to environment variables, headers that carry
    credentials masked in every exchange. Executable jar `testrunner-workbench-web-<version>-exec.jar`
    (`--workspace=<dir>`, `--server.port`, `workbench.token`; `workbench.*` properties: [configuration](docs/configuration.md#workbench)).
  * **`testrunner-workbench-ui`**: the front end – an npm project (TypeScript, Lit, CodeMirror 6, Vite; Vitest, ESLint), built by
    `mvn verify` with a Node that Maven installs into the module (`node.version`, `node.download.root`, `npm.registry` properties;
    `-Dfrontend.skip=true` skips it). Types of the API are generated from `openapi.yaml`; a check fails the build if the bundle
    would need an inline script or `eval`. Pages: Explore, Servers, IGs, Suites.
  * Core, additive: `HttpHeaders.redacted(...)` (one place that masks `Bearer abc` as `Bearer ***`, which the communication log and
    the workbench share); `FhirHttpClient`, `CommunicationLog` and `AccessTokens` are core API now (their public signatures
    declare nullness). Found and fixed on the way: `ExpressionEvaluator` threw a `NullPointerException` for an element the engine
    reports as `null` – the R5 narrative `Patient.text.div`; it is the text `null`, as an assertion sees it.
* **Foundations for a workbench** (phase P0 of [ADR-0028](docs/adr/0028-workbench-vision-and-scope.md); no UI, all additive,
  every piece tested, the [server lab](docs/wiki/server-lab.md) can use them):
  * **Validator attach mode** (`testrunner.validation.mode=attach`, [ADR-0035](docs/adr/0035-validating-testscripts-with-a-local-validator.md)):
    use a validator server that already runs (`validator_cli.jar server <port>`) – a slim runner image next to a validator
    container, or the validator a person keeps warm. The runner never starts, stops or restarts it, so no jar is needed. The
    server fixed its FHIR version and IGs at start, so `validation.attach.fhir-version` and `validation.attach.igs` declare
    them: it is used only for TestScripts of that version and suites whose IGs (and profiles folder) it declares, else the
    assertion is an `error` that says what is missing – never a validation against fewer definitions than the suite has.
    `validation.attach.url` is checked before the run starts (not reachable ⇒ exit code 2); a host other than this machine
    needs `validation.attach.allow-remote=true`, because the resources that are validated are sent to it
    ([configuration](docs/configuration.md#reference), [validation](docs/validation.md#attach-mode)).
  * **`RunListener`** gets `testScriptStarted` and `actionFinished` (default no-ops, so existing listeners are untouched),
    called on the thread of the TestScript, in order: started, each action, finished
    ([ADR-0030](docs/adr/0030-workbench-api-and-live-events.md)).
  * **`RunExchanges`** (core `report`): the exchanges of a run folder by request id – the request and response as written to
    the communication log, the bodies that are no text. `HtmlReportWriter` and `TestReportWriter` use it; it replaces the
    package-private `ExchangeFolders`.
  * **Evaluation API** (core `evaluate` and `engine.AssertionPreview`): `ExpressionEvaluator` evaluates FHIRPath, JSONPath or XPath
    on a body as an assertion does and answers with the typed values or the reason it cannot (a body of the wrong format is
    said, not silently empty); `AssertionPreview` says what the runner would decide about an assertion on an exchange – pass,
    fail with the engine's message, or error – by the engine's own evaluation, with `warningOnly`, the checks before sending and
    the rule "validation off ⇒ pass with a warning" decided by the same code as a run (`AssertionDecision`).
  * **TestScript encoder** (`FhirVersionSupport.writeTestScript(TestScript, AuthoringInfo)`, implemented once in `fhir-hapi`
    for R4 and R5, [ADR-0033](docs/adr/0033-fhir-version-and-testscript-encoder.md)): writes a modelled TestScript as JSON;
    for every sample TestScript `read(write(t))` equals `t`. What a version cannot express is a `TestScriptFormatException` that
    names the element (`stopTestOnFail` in R4, a code its enumeration lacks, an assertion in the teardown, a contained fixture).
    For generation only: a TestScript that is edited is edited as text.
  * **IG API** (core `ig`, [ADR-0036](docs/adr/0036-implementation-guides-and-profiles-in-the-workbench.md)):
    `ImplementationGuides.describe(source)` resolves a package id with version, a folder or a file as a run does and describes
    it – the version found, where it came from (cache, registry, CI build), the checksum state (verified, absent, not checked),
    the dependencies each with how it resolved, the FHIR versions and the profiles it defines (from `.index.json`, else the
    files; what cannot be read is listed, never dropped). `suiteProblems` finds an IG that cannot be used, one for another FHIR
    version and a canonical URL two IGs define. The resolution moved out of `source.PackageSuites` into `ig.PackageResolver`,
    which both use; a run resolves as before.
* **Server lab** (`testrunner-server-lab`, ADR-0027, [guide](docs/wiki/server-lab.md)): a test-only module to try
  FHIRPath, JSONPath and XPath on the responses of a real HAPI FHIR server that has the AT Core profiles of
  `testdata/r4/Profiles` installed (`docker-compose.yml`, port 8090). Experiments are written with a compact
  `LabScript` and run by the real runner; a `Probe` shows what an expression gives; every exchange is listed in the
  console report, in the run's `communication/` folder and in `target/lab-results/wire.log`. IntelliJ run
  configurations are in `.run/` (*Lab: HAPI up/down/reset*, *all experiments*, *playground*, *mvn verify*). The tests are
  skipped when no server can be reached or started. It documents behaviour worth knowing, e.g. `ofType(...)` is rejected
  by the HAPI FHIRPath engines and JSONPath functions find nothing.
* **Server lab on R5**: a second HAPI server (`hapi-r5`, port 8091) with the AT Core profiles of `testdata/r5/Profiles`; every
  experiment and the playground run once per FHIR version (`-Dlab.versions=R4` or `R5` for one), the same `LabScript` is written as an
  R4 or R5 TestScript, results are in `target/lab-results/<r4|r5>/`. A build removes only the servers it started. It pins what
  differs between the versions: `Patient.text.div` has no value in R5, the paging link is `prev` (R4: `previous`), R5 lists the
  specification's profiles as `supportedProfile` too, and `ofType(...)` is rejected in R5 as well. The lab's settings are new:
  `lab.versions`, `lab.r5.fhir-base-url`, `LAB_HAPI_R5_PORT`. `LabServerMain` (the run configurations) takes versions: `up R5`.
* Published container images (ADR-0020): `ghcr.io/mratzenb/fhir-testrunner:X.Y.Z` (the runner) and
  `…:X.Y.Z-validator` (the runner with the HL7 validator 7.0.2, checked against a SHA-256), for amd64 and arm64, built
  by `.github/workflows/image.yml` from a tag `vX.Y.Z`; `edge` follows `main`. A `testrunner` launcher is on the
  `PATH`, for pipelines that replace the entry point.
* A GitHub Action (`uses: mratzenb/FHIR-TestRunner@vX.Y.Z`, `action.yml`) and a GitLab CI template
  (`ci/testrunner.gitlab-ci.yml`) that run the image: [CI integration](docs/wiki/ci-integration.md).
* `LICENSE`: Mozilla Public License 2.0, in every jar (`META-INF/LICENSE`) and in the container images (`/licenses`).
  The executable jar and the images also carry `THIRD-PARTY-NOTICES.txt` (the libraries with license, project page and
  where their source is) and the texts of the licenses of the libraries; the validator image a notice for the validator.
* The `real-validator` job (`RealValidatorIT`) also runs on every pull request and push to `main`, not only nightly.
* TestScripts for several servers (M6.1, ADR-0019): `suites[n].fhir-servers.<index>` maps each
  `TestScript.destination` index to a server (with its own headers and OAuth2). Each operation goes to the server of
  its `destination`, autocreated fixtures are created on, and deleted from, every server, a `metadata.capability`
  with `destination` is checked on that server. Such TestScripts were a `Load` error before; they still are while an
  index is not mapped – the message names the property to set.
* Packages (M6.2, ADR-0018): `package-id` takes `#current` (the CI build of an IG), `#current$<branch>` and `#2.1.x`
  (highest patch release). With validation on, the packages a suite's package depends on are resolved transitively
  into the cache and passed to the validator with the version found. Every package from the registry is verified
  against the registry's checksum (`dist.shasum`); a mismatch stops the run (exit code 2). New setting
  `testrunner.packages.ci-build` (default `https://build.fhir.org`). The downloads use the JVM's proxy and TLS
  settings and the timeouts of `testrunner.http`.
* Binary content (M5.3): a `Binary` read in its native content type (a PDF, an image) is kept byte for byte, can be
  sent again by `sourceId`, and is written to `communication/` as `response.body.pdf` etc. Text bodies are decoded
  with the charset of their `Content-Type`.
* Container image (`testrunner-app/Dockerfile`) and `docker-compose.yml` with HAPI FHIR (M4.1, ADR-0015).
* Report format `html`: `report.html` with every request id linked into `communication/` (M4.2); on in the
  application's defaults.
* `--check`, `--list`, `--testscript`, `--test` (M3, ADR-0014); run and TestScript timeouts, fail-fast, reports on
  Ctrl-C (M2, ADR-0013).

### Fixed

* **A package registry that cannot be reached was reported as `cannot be read: null`**, e.g. without a network. The message says now
  `no connection to packages.fhir.org`.
* **Workbench: red, green, orange and the links could hardly be read on a dark page.** They have a brighter colour there now,
  and the line numbers and the cursor of the editor follow the page too.
* **Workbench: *Check* said twice by which IG a profile is defined.** It is said once now.
* **Workbench: the line under a table row was broken** at the cell with the buttons, and in the list of fixtures at *Lifecycle*, if another
  cell of the row was higher.
* **One validator server for the same definitions.** A suite whose IG is the `Profiles/` folder of another suite started a second
  validator with the same arguments, about 1 GB. Now they share one ([validation.md](docs/validation.md)).
* **Workbench: the page *Runs* showed every failure twice**, above the phase and with its action. It is with the action only now.
* **A package registry that stalled in the middle of a download held the start of a run without end.** If nothing arrives for
  `http.request-timeout`, the package is reported as a configuration problem now (exit code 2). A download that is only slow goes
  on.
* **Workbench: labels were not connected to their fields.** A click on a label puts the cursor into its field now, and a screen
  reader announces every field, also the lists and editors that show no label.
* **Workbench: a slow browser could hold a generation back.** Its events were sent on the thread of the generator; now they are
  handed over, as for a run. The events of a run no longer have the field `last`, which the API description did not name.
* **Workbench: one draft that cannot be read hid all drafts.** `GET /api/v1/drafts` answered 500 if a single `draft.json` was
  broken. That draft is in the list now with the reason (`DraftSummary.problem`), in every suite because its own is not known, and
  can be deleted. The files of a draft are written atomically, and a change writes the new text before it deletes the old.
* **Workbench: a page on another port of this machine counted as the workbench's own.** The `Origin` of a request was compared
  without its port, so with the workbench open in the same browser, `http://localhost:3000` could send requests without a body,
  e.g. cancel a run. It must be the host and port the request is addressed to now. A name of `workbench.allowed-hosts` is
  accepted as before.
* **Headers were written in another order in every run.** `request.http`, `response.http`, `effective-config.yml` and the server
  profiles in `workbench.yml` keep the order now, so that the files of two runs can be compared with `diff`. The same holds
  for the list of reports at the end of the log.
* **Request headers of a TestScript are sent as written.** `requestHeader` `accept: text/plain` replaces the `Accept` of the
  operation (both were sent, because the names were compared with their case), and a repeated `requestHeader` is sent with each
  of its values (only the last one was). A header the HTTP client sets itself, e.g. `Host` – of a TestScript or of
  `fhir-server.headers` – was dropped without a word and shown in `request.http`; now it is a warning before anything is sent,
  and the log shows only what was sent.
* **A configuration that cannot be read gave exit code 1**, which says that a test failed. A missing or broken `--config` file
  and a value of the wrong type give 2 now, as documented. Timeouts that are not positive and URLs that are not http(s) with a
  host (`base-url: localhost:8080/fhir`) are reported with the other problems before the run, not as an error of every request.
* **A misspelled option or property on the command line ran everything.** `--testscipt=…` and
  `--testrunner.select.testscript=…` were ignored, so every TestScript was sent to the server. The runner refuses unknown
  options, arguments that are no option, and unknown `testrunner.*` properties of the command line now (exit code 2, nothing is
  sent). Unknown `testrunner.*` properties of files and of the environment give a warning
  ([configuration](docs/configuration.md#misspelled-options-and-properties)).
* **`junit.xml` could not be read if a message had a control character**, e.g. one a server sent in a value that an
  assertion quotes. Characters XML does not allow are written as U+FFFD (`�`) now, as in `report.html`.
* **An answer of the validator that says nothing was a pass.** An OperationOutcome without issues, a Bundle without entries
  or an issue without a severity counted as valid. The validator writes "All OK" when it found nothing, so such an answer
  does not show that anything was validated: it is an `error` now
  ([validation.md](docs/validation.md#a-green-run-must-prove-that-validation-ran)).
* **A server that stalled in the middle of a response held the run without end.** Neither `http.request-timeout` nor the
  run and TestScript timeouts (checked between actions) ended it. See `http.request-timeout` above.
* **An unexpected exception no longer loses the results of a TestScript, nor leaves its data on the server.** It is an
  `error` of the action in which it happened; the other results stay, and teardown and autodelete run. Before, one
  "Unexpected error" replaced all phases, and the created fixtures were not deleted. Typical cause: a response that claims
  to be JSON and is not, read by a `path`, a variable, a `targetId` or a `sourceId`; the message now says so.
* **Validators that started together on an empty package cache failed each other.** With
  `testrunner.execution.parallelism` above 1, several validator processes installed the same FHIR packages into
  `~/.fhir/packages` at once, and the validator's cache locking does not hold across processes: all but one died with
  `NoSuchFileException: …lock -> …lock-deletion` (exit code 1) and their TestScripts ended as `error`. The first
  validation of each FHIR version, profiles folder and list of IGs now runs alone; the others wait for it and then
  run in parallel (both modes, `PackageCacheGate`, [validation.md](docs/validation.md#validator-processes-and-the-package-cache)).
  Cost: with several such configurations (e.g. an R4 and an R5 suite) their first validations run one after the
  other, once per run. The error message of a validator that produced no result now also names the exception that
  a long stack trace pushed out of the last 15 output lines.

### Changed – API

* Removed, because nothing used them: `ExecutionConfig.withRewriteReferences`, `RunConfiguration.withSelect`,
  `ElementView.typeName()` and the constructor of `ImplementationGuides` that takes a downloader. Use the constructors of the two
  records. In the workbench: `TestScripts.checker()` and the constructor of `Suites` without a clock.
* Several servers (M6.1): `TestScriptResult.fhirServer` (a `String`, `null` if nothing was sent) is now
  `fhirServers`, a list of base URLs (empty if nothing was sent); `TestReportContent.server` is `servers`, one
  `participant` each. `SuiteConfig` has a twelfth component, `fhirServers` (`withFhirServers(…)`);
  `CapabilityRequirement` a sixth, `destination` (the five-argument constructor stays). `result.json` gets
  `fhirServers`.
* `PackagesConfig` has a third component, `ciBuild`; `PackagesConfig.cache(dir)` is the defaults with another cache
  (M6.2).
* The public API is annotated with `jakarta.annotation.Nonnull`/`Nullable` (ADR-0017), and five methods that
  returned `null` for "absent" return an `Optional` now: `FhirServerConfig.base()`, `OperationType.defaultMethod()`,
  `ContentFormat.fromMimeType(…)`, `ContentFormat.fromFileName(…)`, `TestScriptFormatException.fhirVersion()`. Add
  `.orElse(null)` where the old value is needed. New: `Body.ofFile(path)`.
* The bodies of `FhirRequest` and `FhirResponse` are a `model.Body` (bytes, charset, format), not a `String`
  (M5.3). Use `body().text()` (or `FhirResponse.bodyText()`) for the text, `FhirResponse.text(…)` to create a text
  response in a test, `request.withHeaders(…)` in a wrapping `HttpTransport`. `FhirResponse.asBody()` is gone:
  `body()` is the `Body`.
* `TestScript`, `Operation` and `Assertion` have builders (`builder()`, `toBuilder()`); create them by name, not by
  position (M5.1).
* `RunListener` gets a read-only `RunInfo` instead of `RunContext` (M2.5).
* `RunConfiguration` has an eighth component, `select` (M3.2).
