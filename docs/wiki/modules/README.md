# Modules

[Home](../README.md) › Modules

The project has eight Maven modules under the parent `at.hl7.testing:testrunner-parent`, four more for the
[workbench](testrunner-workbench.md) (a local web UI, [ADR-0028](../../adr/0028-workbench-vision-and-scope.md)), plus the
[server lab](testrunner-server-lab.md), a test-only module for experiments against a real server, and the [browser tests](testrunner-workbench-e2e.md) of the workbench (test-only; its tests run on request). Each has one reason to
change ([ADR-0001](../../adr/0001-hexagonal-modules.md)).

```mermaid
flowchart BT
    core["<b>testrunner-core</b><br/>model · engine · HTTP · reports · ports"]
    hapi["<b>testrunner-fhir-hapi</b><br/>generic mapper · FHIRPath"] --> core
    r4["<b>testrunner-fhir-r4</b><br/>R4 context + dialect"] --> hapi
    r5["<b>testrunner-fhir-r5</b><br/>R5 context + dialect"] --> hapi
    r6["testrunner-fhir-r6<br/>(future)"] -.-> hapi
    val["<b>testrunner-validation-cli</b><br/>HL7 validator: process · server"] --> core
    auto["<b>testrunner-spring-boot-autoconfigure</b><br/>binds testrunner.* · wires beans"] --> core
    auto -. optional .-> val
    app["<b>testrunner-app</b><br/>CLI · exec jar · ITs"] --> auto & r4 & r5 & val
    gen["<b>testrunner-workbench-generator-api</b><br/>generator SPI · contract test kit"] --> core
    wb["<b>testrunner-workbench</b><br/>servers · IGs · suites · explore · author · validate · generate"] --> core & val & gen
    web["<b>testrunner-workbench-web</b><br/>REST · security · exec jar"] --> wb & auto
    web -. run time .-> r4 & r5 & ui["<b>testrunner-workbench-ui</b><br/>npm: TypeScript · Lit · CodeMirror"]
    style r6 stroke-dasharray: 5 5
```

`testrunner-test-support` is left out of the diagram. Every module uses it, but only in test scope.

| Module | In one sentence | Size (main code) | Page |
|---|---|---|---|
| `testrunner-core` | The engine and everything that does not depend on a framework or FHIR library. | 135 classes | [core](testrunner-core.md) |
| `testrunner-fhir-hapi` | Reads TestScripts of any FHIR version with HAPI and maps them to the core model. | 9 classes | [fhir-hapi](testrunner-fhir-hapi.md) |
| `testrunner-fhir-r4`, `-r5` | Plug in one FHIR version each: a `FhirContext` and a dialect. | 2 classes each | [fhir-r4 / r5](testrunner-fhir-versions.md) |
| `testrunner-validation-cli` | Validates resources with `validator_cli.jar`, as a process or as a server. | 11 classes | [validation-cli](testrunner-validation-cli.md) |
| `testrunner-spring-boot-autoconfigure` | Binds `testrunner.*` and wires the runner as replaceable Spring beans. | 3 classes | [autoconfigure](testrunner-spring-boot-autoconfigure.md) |
| `testrunner-app` | The executable jar, the end-to-end tests and the architecture rules. | 3 classes | [app](testrunner-app.md) |
| `testrunner-workbench-generator-api` | The contract of a generator ([ADR-0037](../../adr/0037-external-generators.md)), a contract test kit and a fake generator (test-jar). Depends on the core only, so an adapter of another project's library needs nothing else. | 16 classes | [generator-api](testrunner-workbench-generator-api.md) |
| `testrunner-workbench` | The services of the workbench: servers, IG entries and suites of a workspace, the explorer (send, evaluate, preview an assertion), and **authoring** – TestScripts, fixtures, validators, generation and drafts. No Spring, no HTTP server. | 102 classes | [workbench](testrunner-workbench.md) |
| `testrunner-workbench-web` | The workbench as an application: REST under `/api/v1`, the security of a local tool, the executable jar. | 21 classes | [workbench-web](testrunner-workbench-web.md) |
| `testrunner-workbench-ui` | The front end: an npm project built by Maven – TypeScript, Lit, CodeMirror 6, Vite. No Java. | 23 source files | [workbench-ui](testrunner-workbench-ui.md) |
| `testrunner-test-support` | Test doubles: in-memory FHIR server, fake validator, sample data. | test code only | [test-support](testrunner-test-support.md) |
| `testrunner-workbench-e2e` | The workbench in a real browser: Playwright for Java drives Chromium through the pages against the application in the test's JVM, with the test doubles behind it. In every build, but the tests run only with `-Pe2e`, `-Dworkbench.e2e=true` or `WORKBENCH_E2E=true`. | test code only | [workbench-e2e](testrunner-workbench-e2e.md) |
| `testrunner-server-lab` | A playground against HAPI FHIR R4 and R5 with the AT Core profiles: expressions and paths on real responses, each experiment on both versions, the communication log within reach. | test code only | [server-lab](testrunner-server-lab.md) |

## Base packages

All code lives below `at.hl7.testing.runner`:

| Package | Module |
|---|---|
| `core.*` | testrunner-core |
| `fhir.hapi` | testrunner-fhir-hapi |
| `fhir.r4`, `fhir.r5` | testrunner-fhir-r4, testrunner-fhir-r5 |
| `validation.cli` | testrunner-validation-cli |
| `autoconfigure` | testrunner-spring-boot-autoconfigure |
| `app` | testrunner-app |
| `workbench.generator` | testrunner-workbench-generator-api |
| `workbench.*` | testrunner-workbench (`workbench`, `.common`, `.workspace`, `.server`, `.ig`, `.suite`, `.explore`, `.validate`, `.author`, `.generate`) |
| `workbench.web.*` | testrunner-workbench-web (`.api`, `.security`, `.ui`) |
| `testsupport` | testrunner-test-support (in `src/test/java`) |
| `lab` | testrunner-server-lab (in `src/test/java`) |
| `workbench.e2e` | testrunner-workbench-e2e (in `src/test/java`) |

## Which module do I touch?

| Change | Module |
|---|---|
| New assertion type, operation behaviour, phase rule | core (`engine`, `model`) |
| New TestScript element to execute | core (`model`) + fhir-hapi (`TestScriptMapper`) |
| A semantic difference between FHIR versions | fhir-hapi (`TestScriptDialect`) + the version module |
| New FHIR version | new module next to fhir-r5 |
| New report format | core (`report`) or your own `ReportWriter` bean |
| New configuration property | core (`config`) – Spring binds it automatically |
| Validator behaviour | validation-cli |
| Command line options, exit codes | app |
| A server, IG or suite setting of the workbench, what the explorer does | workbench (a service) + its record in `workbench.workspace` |
| What a generator is given or returns, how a generator is tested | workbench-generator-api (and its kit) |
| Adapting another project's generator | a new module that depends on the generator API only, extends `GeneratorContractTest` and is registered by `ServiceLoader` |
| A route of the workbench's API | workbench-web (controller) **and** `openapi.yaml`; the front end follows (its types are generated) |
| A screen of the workbench | workbench-ui |
| A browser test of a screen or of the policy | workbench-e2e (and a Vitest test for the logic of the component) |
| A new test double | test-support |
