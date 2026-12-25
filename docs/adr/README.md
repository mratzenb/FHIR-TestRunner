# Architecture Decision Records

Format: context, decision, alternatives considered, consequences.

**Status.** An ADR is *accepted* and implemented unless its row says *Proposed*: then it is a draft and no rule yet.

**Updates.** A section *Update* at the end of an ADR says what was built or decided later. It adds to the decision; where both
speak about the same thing, the later one applies.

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
| [0010](0010-build.md) | Maven build: BOMs, version properties, enforcer, exec jar (update: an npm front-end module) |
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
| [0028](0028-workbench-vision-and-scope.md) | Workbench: a local web UI to explore, author, validate and run – one engine, files as the truth, nothing silent, UI-free services, **no IG built in, other projects behind a port**; phases P0–P4; the lab stays the test bed |
| [0029](0029-workbench-modules-and-layering.md) | Workbench modules: `testrunner-workbench` (services, no Spring), `-web` (REST, events, security, exec jar), `-ui` (an npm project: Vite, TypeScript, Lit, CodeMirror 6, built by Maven; Dependabot and an SBOM per shipped jar), **optional adapter modules for external generators**; additive core changes (**incl. an IG API**); ArchUnit rules; the CLI and its images stay free of web dependencies |
| [0030](0030-workbench-api-and-live-events.md) | Workbench API: REST and JSON under `/api/v1`, an OpenAPI contract, server-sent events for runs **and generations** (`RunListener` gets action-level events), one active run, the CLI's run folders as the history, **`/igs` and `/generations`** |
| [0031](0031-workbench-security.md) | Workbench security: loopback and a per-start token, `Host`/`Origin` checks, requests only to configured servers, credentials as references, files only below the workspace **(and the package cache)**, untrusted content as text, **a strict CSP with a style nonce for the editor**, **IGs from configured registries only, generators chosen at build time and given no secrets** |
| [0032](0032-workspace-and-server-configuration.md) | Workspace and servers: a folder, one file the workbench owns, server profiles with a FHIR version, **IG entries bound to suites**, references instead of secrets, an effective configuration written with every run **(with the IG versions found)** |
| [0033](0033-fhir-version-and-testscript-encoder.md) | FHIR version in the workbench: explicit and shown **(also for IGs and generators)**, a TestScript encoder per version (round trip with the reader), editing never through the lossy model, no conversion between versions |
| [0034](0034-authoring-testscripts-add-edit-generate.md) | Creating TestScripts: add, edit and generate through read, check, validate **and profile checks**; generators as an SPI producing drafts **of TestScripts and fixtures**; an assertion preview with the engine's own semantics; **fixture management is [0038](0038-fixture-management-in-the-workbench.md)** |
| [0035](0035-validating-testscripts-with-a-local-validator.md) | Validating TestScripts with a local validator: managed or **attached** (`validation.mode=ATTACH`), one version per validator, **IGs from the suite (an attached validator declares its own)**, four visible states, a negative control, never a silent pass |
| [0036](0036-implementation-guides-and-profiles-in-the-workbench.md) | IGs and profiles in the workbench: configuration of the workspace, added by the tester at test time, bound to suites, resolved as a run does; profile coverage checked while authoring; nothing built in for AT Core |
| [0037](0037-external-generators.md) | External generators: a contract and an adapter module per library, for TestScripts and fixtures, before the library's API is known (no adapter yet); text drafts that skip the lossy model, fixtures validated against the suite's IGs, a fake generator and a contract test kit |
| [0038](0038-fixture-management-in-the-workbench.md) | Fixture management in the workbench: one list of the fixtures of a suite, who uses each, where the reference resolves (the runner's own resolution as a core API), validity against the claimed profiles with the suite's IGs read with what the author means (a workspace mark, never in the resource), what this runner does beyond the specification shown as a note |
| [0039](0039-browser-tests-of-the-workbench.md) | Browser tests of the workbench: Playwright for Java in a test-only module `testrunner-workbench-e2e` (in every build, so the IDE has it; the tests run only with `-Pe2e`, `-Dworkbench.e2e=true` or `WORKBENCH_E2E=true`), the application in the test's JVM with the test doubles behind it, every test also fails on a violation of the content security policy; the note on Angular is in 0029 |
| [0040](0040-workbench-container-image.md) | The workbench in a container: a second image from a Dockerfile modelled on the runner's (slim and validator, tags as 0020), a launcher that starts securely (random token, `0.0.0.0`, published on host loopback only), and a demo image plus one compose file with HAPI R4/R5 and AT Core that needs nothing but Docker; smoke tests and CI legs |

0021 is reserved by the [release plan](../wiki/release-plan.md). 0022–0026 belong to the [TestPlan plan](../wiki/testplan-plan.md) and
become *accepted* when its task T0 has decided them. 0028 is the umbrella of 0029–0040, the workbench.
