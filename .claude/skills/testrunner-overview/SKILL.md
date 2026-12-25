---
name: testrunner-overview
description: Map of the FHIR TestScript Runner (TestRunnerOnJava) – modules, packages, key classes, ports, module rules and which other testrunner-* skill covers what. Use first for any work in this repository, when you need to know where something lives, which module may depend on which, or which skill to load next.
---

# FHIR TestScript Runner – overview

Java 25 / Maven re-design of the Python PoC [HL7-AT-TestFhiry-TestRunner](https://github.com/HL7Austria/HL7-AT-TestFhiry-TestRunner). Executes FHIR `TestScript` resources
(R4, R5; R6-ready) against a FHIR server; reports JUnit XML, text summary, JSON; writes a run log and a
communication log of every HTTP exchange. Group `at.hl7.testing`, version `0.1.0-SNAPSHOT`, base package
`at.hl7.testing.runner`.

## Modules (dependencies point towards core)

| Module | Package | Holds | Depends on |
|---|---|---|---|
| `testrunner-core` | `core.{model,engine,http,report,source,spi,config,content,evaluate,ig}` | version-neutral model, engine, HTTP client + communication log, reports, config records, **ports**; for tools on top of the runner (ADR-0028 P0): `evaluate` (an expression on a body), `engine.AssertionPreview` (what an assertion decides on an exchange), `report.RunExchanges` (a run's exchanges by request id), `ig` (resolve and describe IGs) | SLF4J, Jackson, Jayway JsonPath – **no Spring, no HAPI** |
| `testrunner-fhir-hapi` | `fhir.hapi` | generic `TestScriptMapper`, `ElementView`, `HapiFhirPathEvaluator`, `TestReportEncoder`, `TestScriptEncoder`, `TestScriptDialect`, `HapiFhirVersionSupport` | core, `hapi-fhir-base`, Jackson |
| `testrunner-fhir-r4`, `-r5` | `fhir.r4`, `fhir.r5` | `R4Support`/`R5Support` + `R4Dialect`/`R5Dialect`, `META-INF/services` registration | fhir-hapi, `hapi-fhir-structures-rX` |
| `testrunner-validation-cli` | `validation.cli` | `ValidatorCliProfileValidator` (process), `ValidatorServerProfileValidator` + `ValidatorServer` (server), `ValidatorAttachedProfileValidator` (attach: a validator that already runs, never started or stopped) + `ValidatorHttp` (the shared protocol), `PackageCacheGate` + `EngineKey` (first validation per configuration runs alone), `ProfileValidators` factory | core |
| `testrunner-spring-boot-autoconfigure` | `autoconfigure` | `TestRunnerAutoConfiguration`, `ValidatorCliAutoConfiguration`, `RunLogFileListener` | core, Spring Boot |
| `testrunner-app` | `app` | `TestRunnerApplication` (main, `--config`, `--novalidator`, `--check`, `--list`, `--testscript`, `--test`), `RunCommand` (run, check or list; exit code), `ValidatorCheck`; `EndToEndIT`, `RealValidatorIT`, `HapiServerIT`, `ShutdownIT`, `ArchitectureTest` | everything |
| `testrunner-workbench-generator-api` | `workbench.generator` | the contract of a generator (ADR-0037, provisional): `Generator`, `GeneratorInfo`/`GeneratorOption`, `GenerationRequest`/`Result`/`Context`, `Artifact`, `Target`, `ArtifactNames`; test-jar: `GeneratorContractTest` (the kit every generator extends) + `FakeGenerator`; **no Spring, no services** | core |
| `testrunner-workbench` | `workbench.{common,workspace,server,ig,suite,explore,validate,author,generate,run}` | the workbench's services (ADR-0028 P1 + P2 + P3 + P4): servers, IG entries, suites, the explorer; validators, TestScripts, fixtures, profile coverage; generators (exchange, CapabilityStatement), generations, drafts, the structured editor of a TestScript; runs (preview, start, cancel, events, history, effective configuration); immutable records, **no Spring, no HTTP**, core API only (+ two `validation.cli` classes) | core, generator-api, validation-cli (version modules at run time) |
| `testrunner-workbench-web` | `workbench.web.{api,security,ui}` | REST `/api/v1` + `openapi.yaml`, `SecurityFilter`, `IndexController`, `WorkbenchApplication` (exec jar), `WorkbenchArchitectureTest` | workbench, autoconfigure; UI and `-r4`/`-r5` at run time |
| `testrunner-workbench-ui` | – | an **npm project** (TypeScript, Lit, CodeMirror 6, Vite) built by Maven into `META-INF/resources`; no Java | – |
| `testrunner-test-support` | `testsupport` | **test code only** (`src/test/java`, test-jar classifier `tests`): `InMemoryFhirServer`, `FakeValidator`/`FakeValidatorJar`/`FakeValidatorServer` (a validator that is already running), `FakePackageServer` (registry + CI builds), `SampleData` | Jackson, Jetty |
| `testrunner-workbench-e2e` | `workbench.e2e` | **test code only**, **in every build and IDE project** (Playwright's driver is 230 MB, downloaded once) but the tests **run only on request**: `-Pe2e`, `-Dworkbench.e2e=true` or env `WORKBENCH_E2E=true`, else skipped (ADR-0039); IDEA run configs in `.run/` (folder *Browser tests*): the workbench in a real browser – `RunningWorkbench` (the app in this JVM + the test doubles), `BrowserTest` (fresh context per test; every test fails on a CSP violation or a page error), `*IT` flows | workbench-web, test-support (t), Playwright |
| `testrunner-server-lab` | `lab` | **test code only** (`src/test/java`, nothing depends on it): `LabServer` (HAPI R4 + R5 with AT Core by `docker compose`, ports 8090 / 8091), `LabScript` (no version of its own), `Lab`/`LabResult`, `Probe`, `LabIT`/`EachVersion` (every `*IT` once per version), the `*IT` experiments; `.run/` has its IDEA run configurations | core, fhir-r4, fhir-r5, test-support (test scope) |

Other folders: `testrunner-workbench-web/{Dockerfile,docker/workbench}` and `workbench-demo/{Dockerfile,docker-compose.yml,workspace/}` (the workbench image and the demo with HAPI R4 + R5, ADR-0040; smoke tests `ci/smoke-test-workbench-{image,demo}.sh`), `testrunner-app/Dockerfile` (+ `docker/testrunner` launcher) and root `docker-compose.yml` (container
images with and without the HL7 validator, published to GHCR by `.github/workflows/image.yml`, ADR-0015 and ADR-0020; compose
adds HAPI FHIR), root `action.yml` (GitHub Action), `ci/` (GitLab template, `smoke-test-image.sh`; wiki page
`docs/wiki/ci-integration.md`), `LICENSE` (Mozilla Public License 2.0; also in every jar and the images, with `THIRD-PARTY-NOTICES.txt`, see
`testrunner-build-and-run`),
`config/` dev configurations (`dev-r4.yml`, `dev-r5.yml`, `dev-all.yml`, `negative-control.yml`; `lab.yml` and `lab-negative-control.yml` for the lab's HAPI servers on 8090/8091), `workbench-demo/` (the workshop demo of the workbench: `demo.sh`, `screenshots.sh`, the empty suite `workshop-r4`; see `testrunner-workbench`),
`testdata/{r4,r5,samples}/{Test_Scripts,Example_Instances,Profiles}` (PoC data), `docs/` (architecture, ADRs).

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

* `ArchitectureTest` (ArchUnit, app module): core uses no Spring/HAPI/Logback/adapter packages; `fhir.r4` and
  `fhir.r5` do not know each other; `fhir.hapi` uses no `org.hl7.fhir.r4..`/`r5..`; `fhir..` and `validation..` use
  no Spring; core packages are cycle-free; **other modules use only the core API** (`CORE_API_PACKAGES`: `model`,
  `config`, `spi`, `report`, `evaluate`, `ig`; `CORE_API_TYPES`: `TestRunner` (incl. nested `TestRunner.Listed`), `TestRunners`, `RunControl`, `RunListener`, `RunInfo`,
  `AssertionPreview`, `TestScriptInspector`, `ActionVocabulary`, `FhirElement`, `ConfigurationException`, `HttpTransport`, `JdkHttpTransport`, `TimeLimitedHttp`, `Exchange`, `FhirRequest`, `FhirResponse`, `HttpHeaders`,
  `FhirHttpClient` (incl. `ExchangeFailedException`), `CommunicationLog`, `AccessTokens` – the three the workbench's explorer needs) –
  using anything else from outside means adding it to that list on purpose; nobody outside `engine` uses `RunContext`. Spring is therefore only in `autoconfigure`, `app` and `workbench.web`. The workbench modules have their own `WorkbenchArchitectureTest` (in `testrunner-workbench-web`; the same core API list, repeated; the services may use only `ProfileValidators` and `ValidatorAttachedProfileValidator` of `validation..`; the generator API knows nothing of the services, Spring or web).
* Nullness (ADR-0017): every reference-typed parameter, return value and record component of the public API (the
  core API above + every public type of the other modules) has `jakarta.annotation.Nonnull` or `Nullable`
  (`jakarta.annotation-api` in the core, version from the Spring Boot BOM); `ArchitectureTest.
  publicApiDeclaresWhereNullIsAllowed` fails otherwise. A value that may be absent is returned as `Optional`
  (`FhirServerConfig.base()`, `OperationType.defaultMethod()`, `ContentFormat.fromMimeType/fromFileName`,
  `TestScriptFormatException.fhirVersion()`, `HttpHeaders.first`, …), never as `Optional` component or parameter.
  Records that default `null` (config records, `FhirRequest`, `FhirResponse`) have an explicit canonical
  constructor with `@Nullable` parameters and `@Nonnull` components. Annotation on its own line above a method
  (`@Nonnull` / `public Foo bar()`), inline before a parameter; none on primitives. Internal classes: none.
* Compiler: `--limit-modules java.se` – no `com.sun.*`, `sun.*`, `jdk.*` APIs in main or test code.
  `-Xlint:all,-processing,-serial`; no warnings tolerated by convention.
* Enforcer: Java ≥ 25, Maven ≥ 3.9, `testrunner-test-support` only in test scope.
* No global state (ADR-0004): only constants and loggers are static; run state in `RunContext`, TestScript state in
  `ExecutionState`, results are immutable records.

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
| Trying expressions/paths on a real HAPI server (R4 and R5) with the AT Core profiles, the server lab | `testrunner-testing` (section *Server lab*), `docs/wiki/server-lab.md` |
| The workbench: servers, IGs, suites, the explorer, authoring (TestScripts, fixtures, validators, generation, drafts), its REST API, security and front end | `testrunner-workbench` |

## Documentation (source of truth if a skill and the docs disagree)

`README.md`, `CHANGELOG.md` (changes of results/API); `docs/architecture.md`, `fhir-versions.md`, `configuration.md`,
`logging.md`, `validation.md`; `docs/adr/0001`–`0039` (index in `docs/adr/README.md`; 0028–0038 are the workbench, **P0 – the foundations –, P1 – Explore –, P2 – Author: add, edit, check, validate, fixtures, generate –, P3 – Run: run, check, cancel, live events, history, report, effective configuration – and P4 – More: several servers by destination, generate from a CapabilityStatement, the structured editor – are implemented**, see the update notes of 0028–0038). When code changes a documented behaviour, update the
doc, the ADR and the matching skill together.
