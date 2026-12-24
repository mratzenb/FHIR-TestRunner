# ADR-0028: Workbench – a web UI to explore, author, validate and run, in modules of its own

**Status: proposed; P0, P1, P2, P3 and P4 implemented 2026-12** (2026-12-05, revised 2026-12-07: IGs and external generators). The umbrella of ADR-0029 to ADR-0037; builds on
the [server lab](0027-server-lab-module.md).

## Context
The runner is a batch tool: TestScripts are written by hand, run from a command line or a pipeline and read back from
reports. Three things are hard to do that a person wants to do interactively:

* **See what a server answers and what an expression or path makes of it.** The [server lab](0027-server-lab-module.md)
  showed how much that loop is worth: it found that the HAPI engines of R4 and R5 reject `ofType(...)`, and that a wrong JSONPath or
  XPath finds nothing without an error. But the lab is test code, for developers of the runner.
* **Write TestScripts** without knowing the R4 and R5 JSON by heart, and know before a run whether they are valid.
* **Point the runner at servers**, run a selection of TestScripts and watch what happens.

Wanted: a UI that can run tests, add and generate TestScripts and configure the servers to test against; built in modules
of its own; with the FHIR version configurable; and TestScripts validated against a validator running locally.

Two things are certain to change, and the design must not stand in their way:
* **The profiles under test.** The AT Core profiles are in the repository for testing the runner. More IGs and profiles will be
  tested, **added by the tester at the time of testing**. The workbench must manage them – add, check, bind to a suite – and
  must not know any of them ([ADR-0036](0036-implementation-guides-and-profiles-in-the-workbench.md)).
* **Generation by another project.** A project of its own will generate TestScripts and plausible fixtures. Its API is not
  known yet, so authoring needs a boundary it can be adapted to, and nothing that waits for it
  ([ADR-0037](0037-external-generators.md)).

## Decision
* **A workbench**: a local web application with four jobs, delivered in this order:
  1. **Explore** – send a request to a configured server, see the exchange, evaluate FHIRPath, JSONPath and XPath on the
     response as you type, and see what an assertion would decide.
  2. **Configure** – servers (base URL, headers, OAuth2, FHIR version), **IGs and profiles** and their binding to suites,
     suites, validators.
  3. **Author** – add, edit and generate TestScripts **and their fixtures** – by generators of this repository or of other
     projects; check and validate them before they enter a suite.
  4. **Run** – select, run, watch, cancel; results, report and communication of every request.
* **Principles**
  1. *One engine.* The workbench reimplements no rule. It calls `TestRunner`, the evaluators of the version modules and
     `ProfileValidator`. What it needs and is not public becomes a small API of the core ([ADR-0029](0029-workbench-modules-and-layering.md)),
     never a copy.
  2. *Files are the truth.* TestScripts, Example Instances and run folders keep the runner's layout, so everything the
     workbench does can be reviewed in git and repeated from the CLI or a pipeline. No database ([ADR-0032](0032-workspace-and-server-configuration.md)).
  3. *Nothing silent.* As in the runner ([design insights §7](../wiki/design-insights.md#7-never-a-silent-pass)): what was
     not validated is shown as not validated; a generated assertion is a suggestion the author accepts; nothing is written
     without a visible step.
  4. *A local tool.* One user, loopback only ([ADR-0031](0031-workbench-security.md)).
  5. *UI-free services.* The logic has no Spring and no HTTP, so it is testable without a browser and a CLI or an IDE
     plugin could use it.
  6. *Nothing is built in for one IG.* The workbench ships no IG and no profile list. What is tested against is configuration
     of the workspace, bound to suites, added when testing ([ADR-0036](0036-implementation-guides-and-profiles-in-the-workbench.md)).
     AT Core is test data of the runner and the lab, and is treated like any other IG.
  7. *Other projects plug in behind a port.* A generator from another project is reached through a contract and an adapter of
     its own; its types never reach the services or the API ([ADR-0037](0037-external-generators.md)).
* **Modules**: `testrunner-workbench` (the services), `testrunner-workbench-web` (REST, events, security, the executable
  jar) and `testrunner-workbench-ui` (the front end: an npm project with TypeScript, Lit and CodeMirror 6, built by Maven), plus additive changes to the core, the version modules and
  `validation-cli`, and **optional adapter modules**, one per external generator ([ADR-0029](0029-workbench-modules-and-layering.md)).
  The CLI application and its images stay as they are.
* **The decisions the workbench needs**: API and live events [ADR-0030](0030-workbench-api-and-live-events.md); security
  [ADR-0031](0031-workbench-security.md); workspace and server configuration [ADR-0032](0032-workspace-and-server-configuration.md);
  FHIR version and a TestScript encoder [ADR-0033](0033-fhir-version-and-testscript-encoder.md); creating TestScripts
  [ADR-0034](0034-authoring-testscripts-add-edit-generate.md); validation with a local validator
  [ADR-0035](0035-validating-testscripts-with-a-local-validator.md); IGs and profiles
  [ADR-0036](0036-implementation-guides-and-profiles-in-the-workbench.md); external generators
  [ADR-0037](0037-external-generators.md).
* **Phases**, each releasable and each with tests and documentation before the next starts:

  | Phase | Delivers | Needs |
  |---|---|---|
  | P0 Foundations – **implemented 2026-12** ([note](#update-2026-12-p0-foundations-are-implemented)) | no UI: the core API additions (evaluation, exchanges, events, **IG resolution and inspection**), the TestScript encoder for R4 and R5, the validator attach mode; all tested, the lab can use them | – |
  | P1 Explore – **implemented 2026-12** ([note](#update-2026-12-p1-explore-is-implemented)) | the three modules; servers, requests, exchanges, live evaluation, assertion preview; **IG entries, their check and profile list, binding to suites** | P0 evaluation and IG API |
  | P2 Author – **implemented 2026-12** ([note](#update-2026-12-p2-author-is-implemented)) | add, edit, check, validate; **profile coverage**; **fixture management – the most important part of authoring next to evaluation, designed in [ADR-0038](0038-fixture-management-in-the-workbench.md) before P2 started ([ADR-0034](0034-authoring-testscripts-add-edit-generate.md#fixture-management-important-to-design-before-p2))**; generate from an exchange; **the generator contract with fixtures, text drafts and generations, tested with a fake generator; fixtures validated against the suite's IGs** | P0 encoder and attach mode, P1 IGs |
  | P3 Run – **implemented 2026-12** ([note](#update-2026-12-p3-run-is-implemented)) | run, cancel, live progress, history, report, communication viewer; selection as in [ADR-0014](0014-author-workflow.md) (and a check that sends nothing); the effective configuration with the IGs of every run | P1 |
  | P4 More – **implemented 2026-12** ([note](#update-2026-12-p4-more-is-implemented)) | generate from a CapabilityStatement, structured editing of operations and assertions, several-servers mapping ([ADR-0019](0019-several-servers.md)), an image ([ADR-0040](0040-workbench-container-image.md)) | P2, P3 |
  | when its API is known | the adapter of the **external generator** ([ADR-0037](0037-external-generators.md)); not on the critical path, possible from P2 on | P2 |

* **The lab stays the test bed**: its compose file, AT Core profiles and pinned experiments. `Probe` and `LabScript` are
  test code with the jobs the workbench services get (explore, generate). When the services exist, the lab's tests call
  them instead – one implementation, and the lab becomes the workbench's regression suite against a real server. The lab's
  findings seed the notes the UI shows next to an expression ([ADR-0033](0033-fhir-version-and-testscript-encoder.md)). AT Core is
  **the lab's IG, not the workbench's**: the lab installs it into its servers by compose, the workbench treats it as one IG among
  others ([ADR-0036](0036-implementation-guides-and-profiles-in-the-workbench.md)).
* **Non-goals**: a hosted service for several users; a test-management tool (plans are [ADR-0022](0022-testplan-model-and-scope.md)
  and later); a general FHIR client; conversion of TestScripts between FHIR versions; a database; an IG authoring or publishing
  tool, or a package registry browser; installing IGs into a server under test (the lab excepted); bundling or re-implementing
  the external generator; generating tests with a language model (a later generator could, through the same draft, check and
  confirm steps, off by default).

## Alternatives
* *Grow the lab* – tests for developers; no authoring, no server configuration, no UI for anyone else.
* *An IDE plugin* – one IDE; authors of FHIR TestScripts are not all IntelliJ users. Still possible later on top of the
  UI-free services.
* *A desktop application (JavaFX, Electron)* – installation and packaging for no gain over a local web application; the
  browser is where JSON, XML and FHIR viewers are.
* *Postman or Bruno collections* – they evaluate in another engine and would give other answers. The point is to see what
  *this* runner decides.
* *An interactive HTML report* – a static page cannot evaluate an expression or talk to a server.

## Consequences
* Three more modules and a second executable jar (an image later, [ADR-0020](0020-published-images.md) style). The CLI and its
  images get no web dependencies.
* Front-end assets are shipped code: their licenses go into the notices of the jar ([ADR-0020](0020-published-images.md)), and their
  dependencies into an SBOM of the workbench jar and into Dependabot's reach, with a Node toolchain in the build of one module
  ([ADR-0029](0029-workbench-modules-and-layering.md)).
* A new security surface ([ADR-0031](0031-workbench-security.md)), the largest cost of the idea.
* What the UI needs from the engine – evaluation, action-level events, exchange lookup – becomes public API of the core: more
  surface to keep stable, each addition small and additive.
* The lab's `Probe` and `LabScript` have a successor; the lab migrates onto it, and the documentation of the lab says so.
* Two things the workbench stays open for, at a cost: a test of the workbench must run with an IG that is not AT Core, and the
  generator contract is a public interface kept stable before its first user exists ([ADR-0037](0037-external-generators.md) marks
  it provisional).

## Update 2026-12: P0 foundations are implemented
No UI and no new module: every piece of P0 belongs to a module that exists ([ADR-0029](0029-workbench-modules-and-layering.md) puts the
three workbench modules in P1, when something needs them), and all of it is additive.

| P0 item | Where | Decided in |
|---|---|---|
| evaluation: an expression or path on a body, as an assertion does | core `evaluate` (`ExpressionEvaluator`) | [0034](0034-authoring-testscripts-add-edit-generate.md) |
| what an assertion would decide on an exchange | core `engine.AssertionPreview`, one `AssertionDecision` shared with `TestScriptExecution` | [0034](0034-authoring-testscripts-add-edit-generate.md) |
| exchanges of a run by request id | core `report.RunExchanges`, replacing the package-private `ExchangeFolders` | [0030](0030-workbench-api-and-live-events.md) |
| `testScriptStarted`, `actionFinished` | `RunListener` default no-ops; payloads `report.TestScriptStarted`, `report.ActionFinished` | [0030](0030-workbench-api-and-live-events.md) |
| TestScript encoder R4 and R5 | `FhirVersionSupport.writeTestScript`, `AuthoringInfo`, `fhir-hapi` `TestScriptEncoder`; `read(write(t))` equals `t` for every sample | [0033](0033-fhir-version-and-testscript-encoder.md) |
| validator attach mode | `ValidatorMode.ATTACH`, `AttachConfig`, `validation-cli` `ValidatorAttachedProfileValidator` | [0035](0035-validating-testscripts-with-a-local-validator.md) |
| IG resolution and inspection | core `ig` (`ImplementationGuides`, `PackageResolver`); `PackageSuites` uses the resolver, a run resolves as before | [0036](0036-implementation-guides-and-profiles-in-the-workbench.md) |

* **The lab can use them, and does not yet.** The experiments of the lab still call `Probe` and `LabScript`; moving them onto
  `ExpressionEvaluator`, `AssertionPreview` and the encoder is the first thing the workbench's services replace (P1), so that there
  stays one implementation. The lab's findings are pinned in the version modules' tests too (`ofType` is rejected by both HAPI engines,
  and `ExpressionEvaluator` says so instead of finding nothing).
* **ArchUnit**: `core.evaluate` and `core.ig` are in the core API packages, `AssertionPreview` and `http.Exchange` in its types
  (`ArchitectureTest`); the new public types declare `@Nonnull`/`@Nullable` ([ADR-0017](0017-nullness.md)).
* Found on the way, fixed because it is tightly coupled: `TestScript.id` of the model carried HAPI's `TestScript/<id>`; it is the
  logical id now, which the encoder's round trip needs.

## Update 2026-12: P1 Explore is implemented
The three modules exist and are tested: `testrunner-workbench` (the services), `testrunner-workbench-web` (REST, security, the executable
jar) and `testrunner-workbench-ui` (the npm project, built by Maven). Everything of P1's row is there, in the browser too:

| P1 item | Where | Decided in |
|---|---|---|
| servers: profiles, *Check* | `workbench.server` (`ServerProfiles`), page *Servers* | [0032](0032-workspace-and-server-configuration.md) |
| requests and exchanges | `workbench.explore.Explorer`, `ServerConnection` (the runner's `FhirHttpClient` and communication log) | [0030](0030-workbench-api-and-live-events.md), [0031](0031-workbench-security.md) |
| live evaluation | `Explorer.evaluate` (`ExpressionEvaluator`, bounded), notes in `evaluation-notes.json`; the page debounces and drops answers of earlier expressions | [0033](0033-fhir-version-and-testscript-encoder.md) |
| assertion preview | `Explorer.preview` (the version's reader, `AssertionPreview`) | [0034](0034-authoring-testscripts-add-edit-generate.md) |
| IG entries, check, profile list, binding to suites | `workbench.ig` (`IgEntries`), `workbench.suite` (`Suites`), pages *IGs* and *Suites* | [0036](0036-implementation-guides-and-profiles-in-the-workbench.md) |

* **Left for later, on purpose:** importing a runner configuration ([0032](0032-workspace-and-server-configuration.md), *importing is
  reading*); validators and `POST …/validate` (they need `validation-cli` – the dependency joins the services in P2, when it is used);
  the TestScripts of a suite (`…/testscripts`, P2); events and runs (P3). **The lab still calls `Probe` and `LabScript`**; moving it onto
  `ExpressionEvaluator`, `AssertionPreview` and the services is still to do – the explorer's tests pin the same findings (the notes name
  the lab tests that pin them), so nothing is lost meanwhile, but there are two implementations of the lab's `Probe` until it is done.
* **Found on the way, fixed because it is tightly coupled:** `ExpressionEvaluator` threw a `NullPointerException` for an element the
  engine reports as `null` (the R5 narrative `Patient.text.div`, which the lab pinned); it is the text `null` now, as an assertion
  sees it. The module work needs two additive things of the core: `HttpHeaders.redacted` (one place that masks `Bearer abc`, shared by
  the communication log and the API) and `FhirHttpClient`, `CommunicationLog` and `AccessTokens` in the core API list.
* **Verified in a browser** (Chrome, headless) against the executable jar under the strict CSP: the printed link, a server added and
  checked, a request, CodeMirror showing the response, an expression and an assertion evaluated as typed, an IG folder added and
  checked, a suite bound to it – with no CSP violation and no console error.

## Update 2026-12: P2 Author is implemented
One module is added – `testrunner-workbench-generator-api`, the contract of a generator ([ADR-0029](0029-workbench-modules-and-layering.md#update-2026-12-p2--the-generator-api-module-and-the-authoring-packages)) –
and the services, the API and the front end grow; the CLI and its images change in nothing. Fixture management was designed first, in
[ADR-0038](0038-fixture-management-in-the-workbench.md), as the phase table required.

| P2 item | Where | Decided in |
|---|---|---|
| what a run says about a TestScript, without a run | core `engine.TestScriptInspector` (all problems at once, fixtures resolved in the folders given) | [0038](0038-fixture-management-in-the-workbench.md) |
| validators: managed, attached, routing by version and IGs, the negative control, four visible states | `workbench.validate` (`Validators`, `ValidatorBackends`); `ValidationResult.Issue` gets `line` and `col` | [0035](0035-validating-testscripts-with-a-local-validator.md) |
| add, edit, check, validate, delete a TestScript; the same gates for everything that enters a suite | `workbench.author` (`TestScripts`, `TestScriptChecker`, `SuiteFiles`) | [0034](0034-authoring-testscripts-add-edit-generate.md) |
| profile coverage | `workbench.author.ProfileCoverage` | [0036](0036-implementation-guides-and-profiles-in-the-workbench.md) |
| fixture management; fixtures validated against the suite's IGs; expectations | `workbench.author.Fixtures`, the section `fixtures` of `workbench.yml` | [0038](0038-fixture-management-in-the-workbench.md) |
| the generator contract with fixtures, text results, long-running generations, drafts; tested with a fake generator and a contract kit | module `testrunner-workbench-generator-api`; `workbench.generate` (`Generators`, `Generations`, `Drafts`) | [0037](0037-external-generators.md) |
| generate from an exchange, with suggested assertions and their preview | `workbench.generate` (`ExchangeGenerator`, `Suggestions`) | [0034](0034-authoring-testscripts-add-edit-generate.md) |
| validate an exchange of the explorer | `workbench.explore.ExchangeValidator` | [0035](0035-validating-testscripts-with-a-local-validator.md) |
| the API and the pages *Author* and *Validators*, additions to *Explore* | `testrunner-workbench-web`, `testrunner-workbench-ui` | [0030](0030-workbench-api-and-live-events.md) |

* **Left for later, on purpose:** runs, their events and the effective configuration (P3); the structured editor, generation from a
  CapabilityStatement and from a profile, the several-servers mapping (P4); an **adapter of an external generator** – its API is not
  known, so no module of that kind exists (the contract and the kit do); re-targeting a draft to another FHIR version and renaming a
  fixture with its references (see the notes of [0037](0037-external-generators.md) and [0038](0038-fixture-management-in-the-workbench.md));
  the `validateProfileId` of an assertion *preview* stays *not validated* – the validation of what the explorer shows is the `validate`
  route of an exchange. **The lab still calls `Probe` and `LabScript`.**
* **Found on the way, fixed because it is tightly coupled:** the checks a run applies before sending were not reachable without a suite
  and stopped at the first missing fixture – hence the inspector; the contract kit found that the generator of this repository ignored the limit of artifacts.
* **Verified in a browser, by tests:** the P2 pages are covered by the front end's tests (Vitest, jsdom; CodeMirror stood in for, except the line markers), the API by real HTTP in `AuthoringApiTest`, and – added after P2 –
  by 25 browser tests under the strict CSP ([ADR-0039](0039-browser-tests-of-the-workbench.md), module `testrunner-workbench-e2e`, tests run on request): the way in, explore, add/check/save/delete a TestScript, fixtures, validators with their
  negative control, generation from an exchange to a saved TestScript, a read-only suite. The executable jar itself was smoke-tested with `curl` (the link, the generators, a check).
* **Not verified here:** the managed validator was exercised against the fake validator (process and server), not the real
  `validator_cli.jar` in CI – `RealValidatorIT` covers the managed modes, and the negative control of a validator is a test of its own.

## Update 2026-12: P3 Run is implemented
No new module. [ADR-0029](0029-workbench-modules-and-layering.md) had named the package `workbench.run` in `testrunner-workbench` from the start, and what runs
needs from outside it is already there – the runner's `TestRunner`, `RunControl` and `RunListener`, the validators, the package cache. The one piece that could
stand alone, the writer of the effective configuration, is 190 lines of a package-private class that has no reason to change independently of the run that
writes it; it becomes a module when the command line wants it ([ADR-0032](0032-workspace-and-server-configuration.md) already says it may). The CLI and its
images change in nothing, and nothing in the core had to change either: a run is the existing `TestRunner.run` (or `check`) with a `RunControl`.

| P3 item | Where | Decided in |
|---|---|---|
| run, check, cancel, one at a time; the answer carries the id (the folder name) | `workbench.run.Runs` – `TestRunner.run`/`check` on a thread of its own, `RunControl.cancel` | [0030](0030-workbench-api-and-live-events.md), [0013](0013-run-control.md), [0014](0014-author-workflow.md) |
| selection by globs, as `--testscript` and `--test` | `StartRun.testScripts`/`tests` → `SelectConfig`; the preview is `TestRunner.list` | [0014](0014-author-workflow.md) |
| the configuration of a run, built from the profiles, problems before anything starts | `workbench.run.RunConfigurations` (suites with their IGs resolved by `Suites.use`, servers with references resolved, `RunConfiguration.problems()`) | [0032](0032-workspace-and-server-configuration.md) |
| the effective configuration of every run, IGs with the version found | `workbench.run.EffectiveConfig` → `runs/run_<time>/effective-config.yml`, bound back to the same `RunConfiguration` by Spring in `RunsApiTest` | [0032](0032-workspace-and-server-configuration.md), [0036](0036-implementation-guides-and-profiles-in-the-workbench.md) |
| secrets "asked for at the start of the run, kept in memory only" | `StartRun.secrets`, write-only | [0032](0032-workspace-and-server-configuration.md) |
| the validators of a run | `Validators.forRun()`: the runner's `ProfileValidator` port, routed as authoring is | [0035](0035-validating-testscripts-with-a-local-validator.md) |
| live progress, reconnecting by `Last-Event-ID` | `RunEvent`, a `RunListener` of the run, server-sent events at `/runs/{id}/events` | [0030](0030-workbench-api-and-live-events.md) |
| history – the folders of `runs/`, whoever made them | `workbench.run.RunFolders` reads `result.json` back into the runner's own `RunResult` | [0030](0030-workbench-api-and-live-events.md) |
| result, the communication viewer, the report, the log | `/runs/{id}`, `…/exchanges/{requestId}`, `…/report`, `…/effective-config`, `…/log` | [0030](0030-workbench-api-and-live-events.md), [0031](0031-workbench-security.md) |
| the page *Runs* | `testrunner-workbench-ui` (`wb-runs`, `wb-run-start`, `wb-run-detail`) | [0030](0030-workbench-api-and-live-events.md) |
| the flow in a real browser | `testrunner-workbench-e2e` (`RunsIT`) | [0039](0039-browser-tests-of-the-workbench.md) |

* **Left for later, on purpose:** the link from a failed `autocreate` to the *fixture* ([0038](0038-fixture-management-in-the-workbench.md)) – the exchange is
  linked, because the request id in the message of the Setup phase is a button; the structured editor, generation from a CapabilityStatement, the several-servers
  mapping (P4); several runs at once (still one, [0030](0030-workbench-api-and-live-events.md)); the selection and options of the last run in `workbench.yml`; importing and
  exporting a runner configuration; paging of the history (the newest 200 folders are listed, older ones stay on disk); the events of a run of an earlier start (the
  folder is the record). **The lab still calls `Probe` and `LabScript`.**
* **Known limits of what was built:**
  * *The effective configuration names one validator.* The workbench routes per request (attached validators of the version, then the managed one), which one `RunConfiguration` cannot say: the file describes the managed
    validator, else the first attached one, and a comment lists the others. The CLI repeats the run with that one validator.
  * *The page refreshes by asking.* While a run is followed, each `testscript-started` and `testscript-finished` event is followed by one `GET /runs/{id}` to refresh the rows and phases – the events carry the counters, not
    the whole TestScript. Cheap for one person's runs; a richer event would remove it.
  * *Typed secrets travel with the preview too*, so that the preview can say `ready`; they stay in the form when a start is refused (`409`, a problem) and are cleared after a start that was accepted. They are never in an address, a log, a
    file or an answer.
  * *The preview says nothing about the validator for a `check`* – a check validates only the TestScripts, and only if the form asks for it.
  * *The cancel is the runner's*: it is checked between actions ([ADR-0013](0013-run-control.md)), so the state is `stopping` until the running request has finished and the teardown has run.
  * *The front-end bundle is about 500 kB* and Vite warns; splitting it (CodeMirror loaded when an editor opens) is a later change, not a correctness one.
  * *The `browser` job of CI has still not run on GitHub* ([ADR-0039](0039-browser-tests-of-the-workbench.md)); `RunsIT` ran on macOS with the installed Chrome, three times in a row without a failure.
* **Found on the way, fixed because it is tightly coupled:** a run needed a validator of the runner's kind that routes as authoring does (`Validators.forRun`); the
  security filter answered every response with `frame-ancestors 'none'`, which would have made the report unframeable, so the one report route has its own policy
  ([0031](0031-workbench-security.md)); `OpenApiContractTest` could not see the record of a server-sent event, so it names `RunEvent` once.
* **Verified:** `RunsTest` (the service: preview, problems, a run, events, reconnecting, selection, a failing assertion, an exchange, check, one at a time and cancel, secrets
  written nowhere, history and a reread after a restart, ids that are not folders), `RunValidatorTest`, `YamlTest`, `RunsApiTest` (real HTTP, the report's frame policy, the
  `testrunner.log` of the application's listener, and the effective configuration bound by Spring's `Binder` to the configuration the run ran with), the front end's tests and
  `RunsIT` in a browser under the strict CSP.

## Update 2026-12-24: distribution as a container is proposed (implemented with P4)
[ADR-0040](0040-workbench-container-image.md) proposes an image of the workbench and a demo that needs only Docker. Principle 6 holds: the product's images carry no Implementation
Guide, the AT Core demo is a separate image on top of them. A hosted service for several users stays a non-goal.

## Update 2026-12: P4 More is implemented
No new module, again on purpose. The generator from a CapabilityStatement is a second built-in generator next to `ExchangeGenerator` – it uses the same contract
([ADR-0037](0037-external-generators.md)), is found the same way and has no dependency the services module lacks; the structured editor is a service of `workbench.author` that
edits the text of a TestScript by the path of an element, as [ADR-0033](0033-fhir-version-and-testscript-encoder.md) and [ADR-0034](0034-authoring-testscripts-add-edit-generate.md) said it would; the mapping
is a field of the suite. Nothing here changes independently of the services around it (the same reasoning as for P3), and the front end stayed in its module. The image is the work of
[ADR-0040](0040-workbench-container-image.md) and touches the build, not the code.

| P4 item | Where | Decided in |
|---|---|---|
| several servers: the destinations of a TestScript mapped to servers of the workspace | `Suite.fhirServers` → `SuiteConfig.fhirServers` in `RunConfigurations`; `TestScript.destinationIndexes()` in the core; the preview says `destinations` and warns about one nobody maps | [0019](0019-several-servers.md), [0032](0032-workspace-and-server-configuration.md) |
| generate from a CapabilityStatement | `workbench.generate.CapabilityGenerator` (id `capability`; options `resourceTypes`, `writes`), fed by `TargetSpec.text` – the pasted statement or the response of an exchange | [0034](0034-authoring-testscripts-add-edit-generate.md), [0037](0037-external-generators.md) |
| structured editing of operations and assertions | `workbench.author.TestScriptStructure` (`POST /suites/{suite}/testscripts/structure`, `GET /testscript-schemas/{version}`), the schema built from `core.engine.ActionVocabulary`; `wb-structure` in the UI | [0033](0033-fhir-version-and-testscript-encoder.md), [0034](0034-authoring-testscripts-add-edit-generate.md) |
| an image – **implemented 2026-12-24** | workbench and demo images, launcher, compose file, CI legs and smoke tests (`testrunner-workbench-web/Dockerfile`, `workbench-demo/`, `ci/`, `image.yml`); the security rules are unchanged | [0040](0040-workbench-container-image.md) |
| the flows in a real browser | `testrunner-workbench-e2e` (`SeveralServersIT`, `GenerateFromCapabilityIT`, `StructuredEditIT`) | [0039](0039-browser-tests-of-the-workbench.md) |

* **The mapping follows ADR-0019.** A TestScript with one destination goes to the server mapped to it, else to the server of the suite (or of the run); one with several needs *every* index
  mapped, with no fallback. A server chosen for the whole run does not replace a mapping – the preview warns about it. An unmapped destination is a **warning**, not a problem: the other
  TestScripts run, and the selection may leave the one that needs it out. The mapping is validated when a suite is saved (an index from 1 to 20, a server that exists), a server a suite maps
  is *in use*, and `effective-config.yml` writes it, so the command line repeats the run.
* **The generator writes smoke tests, and says what it did not write.** One TestScript for each declared resource type – read, vread, update, history of an instance, search, history of a type,
  create-and-delete, each only for an interaction the statement declares – and one for the server. A fixture is an Example Instance *of the suite* (`Type-id.json`); a type with none, a `writes` option that is off, a statement without a delete, and what needs values only the
  author knows (search parameters, operations, patch) are listed in the notes instead of being guessed. The statement's URL is never copied into a TestScript.
  `CapabilityRunTest` runs what it generates against the in-memory server, so the output is shown to be a TestScript the runner passes, not only one it reads.
* **The editor edits the text, not a model.** Edits are `set`, `clear`, `add-action`, `remove-action`, `move-action`, `add-test`, `remove-test`, `move-test`, each on a strictly validated path
  (`setup`, `teardown`, `test[i]`, `…action[j]`) and applied together or not at all; unknown elements stay, the key order stays, the result is two-space-indented JSON. XML is shown as
  *not editable* with the reason – a structure over XML would need its own tree editor, and a TestScript in XML is edited as text. The form of each action is drawn from a schema the
  server serves per FHIR version, built from `ActionVocabulary` (the runner's own rules, so a check the runner does not support is offered with that warning, never silently) and pinned by
  `TestScriptStructureTest` against the R4 and R5 readers.
* **Changes outside the services, additive:** `TestScript.destinationIndexes()`, `TestRunner.Listed.destinations()` and `run --list` showing them; `core.engine.ActionVocabulary` (in the core API list of
  both architecture tests, as is `core.content.FhirElement`, which the generator reads); `Target.text` in the generator contract, whose test kit now stubs the Example Instances a
  request names, so a generator that needs a fixture can be held to the contract.
* **Answers to the open points:** the *known mismatch* of [0030](0030-workbench-api-and-live-events.md) – the target of a generation has a `text` of its own now; the revisit criterion (a) of the Angular
  note in [0029](0029-workbench-modules-and-layering.md) – the structured editor is one component with a set of pure functions in `src/lib` and needed **no form library**, so the front end stays as it is
  (about 7,300 lines in 57 files, 30 test files with 490 tests).
* **Found on the way, fixed because it is tightly coupled:** Spring's YAML loader throws a `ClassCastException` on a numeric map key, so `fhir-servers: {1: …}` as written in `config/dev-all.yml` and
  `docs/configuration.md` could not be loaded; both quote the key (`"1":`), and the writer of `effective-config.yml` quotes any key that is not a name. The schema of the editor was first written from
  the R4 reader and was wrong for R5 (other response codes) – the pin test found it; `compareToSourceId` must come with exactly one of `compareToSourcePath` and `compareToSourceExpression`, or none of the three.
* **Not done, on purpose:** structured editing of a TestScript in XML; editing fixtures, variables, profiles or metadata as forms (the text view does it); generation **from a profile** (still later) and
  from a CapabilityStatement of a URL (the statement is pasted or comes from an exchange – the workbench does not fetch it on its own); merging a generated TestScript
  into one that exists (a generation is a draft, saved as a file of its own).
* **Verified:** `ActionVocabularyTest`, `TestScriptStructureTest` (19 tests; both versions), `CapabilityGeneratorTest` (the contract kit plus the generator's own cases), `CapabilityRunTest`,
  `SeveralServersRunsTest`, `SuitesTest`, `TestScriptsTest`, `RunsApiTest` (the mapping bound back by Spring's `Binder`), `AuthoringApiTest`, `OpenApiContractTest`, the front end's tests and the three
  browser tests under the strict CSP.
