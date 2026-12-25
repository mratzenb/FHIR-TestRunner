---
name: testrunner-overview
description: Map of the FHIR TestScript Runner (TestRunnerOnJava) – modules, packages, key classes, ports, module rules and which other testrunner-* skill covers what. Use first for any work in this repository, when you need to know where something lives, which module may depend on which, or which skill to load next.
---

# FHIR TestScript Runner: overview

Executes FHIR `TestScript` resources (R4, R5; R6-ready) against a FHIR server; writes reports, a run log and a communication
log of every exchange. Java 25 re-design of a Python PoC. Group `at.hl7.testing`, base package `at.hl7.testing.runner`. The
rules for every change are in `CLAUDE.md`.

## Modules (dependencies point towards core)

| Module | Package | Holds |
|---|---|---|
| `testrunner-core` | `core.{model,engine,http,report,source,spi,config,content,evaluate,ig}` | version-neutral model, engine, HTTP client and communication log, reports, configuration records, the **ports**; `evaluate`, `ig`, `engine.AssertionPreview`, `report.RunExchanges` for tools on top. **No Spring, no HAPI** |
| `testrunner-fhir-hapi` | `fhir.hapi` | what all FHIR versions share: `TestScriptMapper`, `ElementView`, `HapiFhirPathEvaluator`, the encoders |
| `testrunner-fhir-r4`, `testrunner-fhir-r5` | `fhir.r4`, `fhir.r5` | one version each: `R4Support` + `R4Dialect`, `R5Support` + `R5Dialect`, found with `ServiceLoader` |
| `testrunner-validation-cli` | `validation.cli` | profile validation with the HL7 validator: process, server and attach mode, `ProfileValidators` factory |
| `testrunner-spring-boot-autoconfigure` | `autoconfigure` | the beans: `TestRunnerAutoConfiguration`, `ValidatorCliAutoConfiguration`, `RunLogFileListener` |
| `testrunner-app` | `app` | the command line: `TestRunnerApplication`, `RunCommand`, `UnknownProperties`, `ValidatorCheck`; the end-to-end tests and the rules (`ArchitectureTest`, `SourceStyleTest`, `DocumentationTest`) |
| `testrunner-workbench-generator-api` | `workbench.generator` | the contract of a generator and its test kit `GeneratorContractTest`; depends on the core only |
| `testrunner-workbench` | `workbench.{common,workspace,server,ig,suite,explore,validate,author,generate,run}` | the services of the workbench; no Spring, no HTTP server, core API only (and two classes of `validation.cli`) |
| `testrunner-workbench-web` | `workbench.web.{api,security,ui}` | REST `/api/v1`, `openapi.yaml`, security, `WorkbenchApplication`, `WorkbenchArchitectureTest` |
| `testrunner-workbench-ui` | – | the front end: npm project (TypeScript, Lit, CodeMirror 6, Vite), built by Maven |
| `testrunner-test-support` | `testsupport` | test doubles, **test code only**: `InMemoryFhirServer`, `FakeValidatorJar`, `FakePackageServer`, `SampleData`, … |
| `testrunner-workbench-e2e` | `workbench.e2e` | the workbench in a real browser, **test code only**; runs on request |
| `testrunner-server-lab` | `lab` | experiments against real HAPI servers, **test code only**; needs Docker |

Other folders: `config/` (development configurations; `config/negative-control.yml` must fail), `testdata/` (`r4`, `r5`,
`samples`, `several-servers`), `docs/`, `ci/` (GitLab template, smoke tests of the images), `.github/workflows/`,
`workbench-demo/` (demo with HAPI R4 and R5), `action.yml` (GitHub Action), `docker-compose.yml` (runner and HAPI), `.run/`
(IDEA run configurations). The Dockerfiles are in `testrunner-app/` and `testrunner-workbench-web/`.

## Ports (in core) and their implementations

| Port | Purpose | Implementations |
|---|---|---|
| `spi.FhirVersionSupport` | read TestScripts of one version, write a TestScript (`writeTestScript`, with `AuthoringInfo`), FHIRPath for it, write its TestReports | `R4Support`, `R5Support` via `ServiceLoader` |
| `spi.ProfileValidator` | `validateProfileId` + check of each TestScript | `ValidatorCliProfileValidator`, `ValidatorServerProfileValidator`, `ValidatorAttachedProfileValidator`, `ProfileValidator.DISABLED` |
| `http.HttpTransport` | send one request (functional interface) | `JdkHttpTransport` |
| `report.ReportWriter` | one report format, selected by `format()` | `JUnitXmlReportWriter` (`junit`), `SummaryReportWriter` (`summary`), `JsonReportWriter` (`json`), `TestReportWriter` (`testreport`), `HtmlReportWriter` (`html`) |
| `engine.RunListener` | run / TestScript / action events (`testScriptStarted`, `actionFinished`, …), with a read-only `RunInfo` (not `RunContext`) | `RunLogFileListener` |

Entry points: `TestRunner.run(RunConfiguration)` or `run(RunConfiguration, RunControl)` (stoppable, ADR-0013);
`TestRunner.check(…)` loads and checks without sending, `TestRunner.list(…)` says what would run, `RunConfiguration.select`
narrows all three (ADR-0014); without Spring `TestRunners.create(HttpConfig, ProfileValidator)`
and `ProfileValidators.create(ValidationConfig)`.

## Rules that the build enforces

* `ArchitectureTest`: the core uses no Spring, HAPI, Logback or adapter; `fhir.r4` and `fhir.r5` do not know each other;
  `fhir.hapi` uses no version-specific HAPI package; Spring is only in `autoconfigure`, `app` and `workbench.web`; no cycles
  between core packages; nobody outside `engine` uses `RunContext`.
* **Other modules use only the core API**: the packages `CORE_API_PACKAGES` and the types `CORE_API_TYPES` in
  `ArchitectureTest`, repeated in `WorkbenchArchitectureTest`. Using another type from outside means adding it to both on
  purpose.
* Nullness (ADR-0017): records that default `null` (configuration records, `FhirRequest`, `FhirResponse`) have an explicit
  canonical constructor with `@Nullable` parameters and `@Nonnull` components. The annotation is on its own line above a
  method, inline before a parameter; none on primitives, none in internal classes.
* Compiler: `--limit-modules java.se`, so no `com.sun.*`, `sun.*` or `jdk.*`, in tests either; a warning fails the build.
* Enforcer: Java 25, Maven 3.9, `testrunner-test-support` only in test scope.

## Which skill next

| Task | Skill |
|---|---|
| Build, run tests, run the jar, Maven/POM changes | `testrunner-build-and-run` |
| Engine behaviour: operations, assertions, fixtures, variables, outcomes, parallelism | `testrunner-execution-engine` |
| R4/R5 mapping, version detection, `TestScriptMapper`, adding R6 | `testrunner-fhir-versions` |
| Profile validation, validator process/server mode, the negative control | `testrunner-validation` |
| `testrunner.*` properties, `RunConfiguration`, Spring beans, library use | `testrunner-configuration` |
| Run log, request ids, communication log, reports | `testrunner-logging-and-reports` |
| Writing or fixing tests, test doubles, test data, browser tests (Playwright) | `testrunner-testing` |
| Trying expressions/paths on a real HAPI server (R4 and R5) with the AT Core profiles, the server lab | `testrunner-testing` › server lab, `docs/wiki/server-lab.md` |
| The workbench: servers, IGs, suites, the explorer, authoring (TestScripts, fixtures, validators, generation, drafts), its REST API, security and front end | `testrunner-workbench` |

## Documentation (right if a skill and the docs disagree)

`README.md` · `CHANGELOG.md` (changes of results and API) · `docs/architecture.md`, `docs/configuration.md`,
`docs/fhir-versions.md`, `docs/logging.md`, `docs/validation.md` · the tour in `docs/wiki/README.md` · decisions in
`docs/adr/README.md` (from 0028 on the workbench; 0022 to 0026 are plans).
