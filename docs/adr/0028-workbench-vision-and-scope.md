# ADR-0028: Workbench – a web UI to explore, author, validate and run, in modules of its own

**Status: proposed** (2026-12-05). The umbrella of ADR-0029 to ADR-0035; builds on the [server lab](0027-server-lab-module.md).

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

## Decision
* **A workbench**: a local web application with four jobs, delivered in this order:
  1. **Explore** – send a request to a configured server, see the exchange, evaluate FHIRPath, JSONPath and XPath on the
     response as you type, and see what an assertion would decide.
  2. **Configure** – servers (base URL, headers, OAuth2, FHIR version), suites, validators.
  3. **Author** – add, edit and generate TestScripts; check and validate them before they enter a suite.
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
* **Modules**: `testrunner-workbench` (the services), `testrunner-workbench-web` (REST, events, security, the executable
  jar) and `testrunner-workbench-ui` (static front end), plus additive changes to the core, the version modules and
  `validation-cli` ([ADR-0029](0029-workbench-modules-and-layering.md)). The CLI application and its images stay as they are.
* **The decisions the workbench needs**: API and live events [ADR-0030](0030-workbench-api-and-live-events.md); security
  [ADR-0031](0031-workbench-security.md); workspace and server configuration [ADR-0032](0032-workspace-and-server-configuration.md);
  FHIR version and a TestScript encoder [ADR-0033](0033-fhir-version-and-testscript-encoder.md); creating TestScripts
  [ADR-0034](0034-authoring-testscripts-add-edit-generate.md); validation with a local validator
  [ADR-0035](0035-validating-testscripts-with-a-local-validator.md).
* **Phases**, each releasable and each with tests and documentation before the next starts:

  | Phase | Delivers | Needs |
  |---|---|---|
  | P0 Foundations | no UI: the core API additions, the TestScript encoder for R4 and R5, the validator attach mode; all tested, the lab can use them | – |
  | P1 Explore | the three modules; servers, requests, exchanges, live evaluation, assertion preview | P0 evaluation API |
  | P2 Author | add, edit, check, validate; generate from an exchange | P0 encoder and attach mode |
  | P3 Run | run, cancel, live progress, history, report, communication viewer; selection as in [ADR-0014](0014-author-workflow.md) | P1 |
  | P4 More | generate from a CapabilityStatement, structured editing of operations and assertions, several-servers mapping ([ADR-0019](0019-several-servers.md)), an image | P2, P3 |

* **The lab stays the test bed**: its compose file, AT Core profiles and pinned experiments. `Probe` and `LabScript` are
  test code with the jobs the workbench services get (explore, generate). When the services exist, the lab's tests call
  them instead – one implementation, and the lab becomes the workbench's regression suite against a real server. The lab's
  findings seed the notes the UI shows next to an expression ([ADR-0033](0033-fhir-version-and-testscript-encoder.md)).
* **Non-goals**: a hosted service for several users; a test-management tool (plans are [ADR-0022](0022-testplan-model-and-scope.md)
  and later); a general FHIR client; conversion of TestScripts between FHIR versions; a database; generating tests with a
  language model (a later generator could, through the same draft, check and confirm steps, off by default).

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
* Front-end assets are shipped code: their licenses go into the notices of the jar ([ADR-0020](0020-published-images.md)).
* A new security surface ([ADR-0031](0031-workbench-security.md)), the largest cost of the idea.
* What the UI needs from the engine – evaluation, action-level events, exchange lookup – becomes public API of the core: more
  surface to keep stable, each addition small and additive.
* The lab's `Probe` and `LabScript` have a successor; the lab migrates onto it, and the documentation of the lab says so.
