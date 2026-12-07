# Architecture Decision Records

Format: context, decision, alternatives considered, consequences. Status of all: *accepted* (proof of concept, 2026-10).

| # | Decision |
|---|---|
| [0001](0001-hexagonal-modules.md) | Hexagonal core with adapters, split into Maven modules |
| [0002](0002-spring-boot-at-the-edge.md) | Spring Boot 4 only at the edge; framework-free core |
| [0003](0003-configuration.md) | One immutable configuration object, externalized via Spring Boot binding |
| [0004](0004-no-global-state.md) | No global state: run context and execution state are passed explicitly |
| [0005](0005-fhir-version-mapping.md) | Version-neutral model, one generic HAPI mapper, a dialect per FHIR version |
| [0006](0006-validator-cli.md) | Profile validation with the HL7 Validator CLI as an external process (extended by 0011) |
| [0007](0007-logging.md) | SLF4J + MDC, a log file and a communication folder per run, run-wide request ids |
| [0008](0008-parallel-execution.md) | Parallelism across TestScripts, never within one |
| [0009](0009-testing.md) | Tests without FHIR server, network or real validator |
| [0010](0010-build.md) | Maven build: BOMs, version properties, enforcer, exec jar |
| [0011](0011-validator-server-mode.md) | Validator server mode with fallback to one process per validation (default since 2026-10) |
| [0012](0012-reference-rewriting.md) | Rewriting references to fixtures created on the server: a configurable convenience of this runner |
| [0013](0013-run-control.md) | Run control: timeouts, fail-fast and cancel, checked between actions, never a killed thread; reports always written, also on Ctrl-C |
| [0014](0014-author-workflow.md) | Author workflow: a check mode that loads and checks TestScripts without a server and sends nothing; selecting TestScripts and tests, and listing what would run |
| [0015](0015-container-image.md) | Container image: the runner on a Java 25 JRE, everything else mounted; a compose file with HAPI FHIR (published since 0020) |
| [0016](0016-typed-comparisons.md) | Assertions compare values by their FHIRPath type: numbers by value, dates and times as points in time; what cannot be compared fails with the reason |
| [0017](0017-nullness.md) | The public API says where null is allowed: jakarta `@Nonnull`/`@Nullable` on every reference-typed position, `Optional` for absent return values, checked by `ArchitectureTest` |
| [0018](0018-package-resolution.md) | Package resolution: `#current`, `2.1.x` and dependencies as the HL7 validator reads them, resolved transitively into the shared cache, every released package verified against the registry's checksum; one closed HTTP client with the JVM's proxy and TLS settings |
| [0019](0019-several-servers.md) | Several servers: each `TestScript.destination` index mapped to a server of the suite (`suites[n].fhir-servers`), every index required, no fallback; fixtures created on each server, capabilities checked per destination |
| [0020](0020-published-images.md) | Published images on GHCR: the runner with and without the HL7 validator, one Dockerfile; a launcher, a GitHub Action and a GitLab template as thin wrappers; Java 25 LTS; MPL 2.0 |
| [0022](0022-testplan-model-and-scope.md) | *Proposed.* TestPlan: a thin neutral model; the plan says what, the TestScript how; what is executed, shown or refused |
| [0023](0023-testplan-discovery-and-selection.md) | *Proposed.* TestPlans in a folder of their own, script references resolved inside the suite only, reference-once, selection |
| [0024](0024-testplan-execution.md) | *Proposed.* A plan expands into TestScript executions, run one after the other in `sequence` order; plans are the unit of scheduling; cases that cannot run are `skip` with the reason |
| [0025](0025-testplan-results-and-reports.md) | *Proposed.* A plan node next to the flat TestScript list; all five report writers adapted additively; one TestReport per TestScript with an extension |
| [0026](0026-testplan-and-fhir-versions.md) | *Proposed.* TestPlan only from FHIR R5 (R4 says so); plan and TestScripts may differ in version; R6 is a separate decision |
| [0027](0027-server-lab-module.md) | Server lab: a test-only module with HAPI FHIR R4 and R5 and the AT Core profiles (docker compose), experiments with expressions and paths through the real runner on both versions, a probe, and the communication log within reach |
| [0028](0028-workbench-vision-and-scope.md) | *Proposed.* Workbench: a local web UI to explore, author, validate and run – one engine, files as the truth, nothing silent, UI-free services; phases P0–P4; the lab stays the test bed |
| [0029](0029-workbench-modules-and-layering.md) | *Proposed.* Workbench modules: `testrunner-workbench` (services, no Spring), `-web` (REST, events, security, exec jar), `-ui` (static, no build step); additive core changes; ArchUnit rules; the CLI and its images stay free of web dependencies |
| [0030](0030-workbench-api-and-live-events.md) | *Proposed.* Workbench API: REST and JSON under `/api/v1`, an OpenAPI contract, server-sent events for runs (`RunListener` gets action-level events), one active run, the CLI's run folders as the history |
| [0031](0031-workbench-security.md) | *Proposed.* Workbench security: loopback and a per-start token, `Host`/`Origin` checks, requests only to configured servers, credentials as references, files only below the workspace, untrusted content as text |
| [0032](0032-workspace-and-server-configuration.md) | *Proposed.* Workspace and servers: a folder, one file the workbench owns, server profiles with a FHIR version, references instead of secrets, an effective configuration written with every run |
| [0033](0033-fhir-version-and-testscript-encoder.md) | *Proposed.* FHIR version in the workbench: explicit and shown, a TestScript encoder per version (round trip with the reader), editing never through the lossy model, no conversion between versions |
| [0034](0034-authoring-testscripts-add-edit-generate.md) | *Proposed.* Creating TestScripts: add, edit and generate through read, check and validate; generators as an SPI producing drafts; an assertion preview with the engine's own semantics |
| [0035](0035-validating-testscripts-with-a-local-validator.md) | *Proposed.* Validating TestScripts with a local validator: managed or **attached** (`validation.mode=ATTACH`), one version per validator, four visible states, a negative control, never a silent pass |

0021 is reserved by the [release plan](../wiki/release-plan.md). ADRs marked *proposed* are drafts: those of 0022–0026 for the
[TestPlan plan](../wiki/testplan-plan.md), which become *accepted* when its task T0 has decided them; those of 0028–0035 for the
workbench, with 0028 as the umbrella and its phases P0–P4 as the order of work.
