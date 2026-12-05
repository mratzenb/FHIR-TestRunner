# testrunner-server-lab

[Home](../README.md) › [Modules](README.md) › testrunner-server-lab

A playground and test bed against a **real FHIR server**: HAPI FHIR with the HL7 AT Core profiles, experiments with
FHIRPath, JSONPath and XPath on its responses, and the communication log of every exchange. Test code only; nothing
depends on it. The guide is [Server lab](../server-lab.md), the decisions are in
[ADR-0027](../../adr/0027-server-lab-module.md).

## Layout

Like [test-support](testrunner-test-support.md), the code is in `src/test/java` (package `at.hl7.testing.runner.lab`);
the main jar is empty. Its dependencies (core, fhir-r4, test-support, JUnit, AssertJ, Logback) are all in test scope.

| File | What it is |
|---|---|
| `docker-compose.yml` | HAPI v8.12.0-1 on port 8090 with the AT Core package built from `testdata/r4/Profiles` |
| `LabServer` | Which server (`lab.fhir-base-url`, else the lab's), is it there and does it know AT Core, start it with `docker compose` if not; skips the tests with the reason otherwise |
| `LabServerMain` | `up`, `down`, `reset`, `status` – behind the IDE run configurations |
| `LabScript` | A compact builder for an R4 TestScript: fixtures, operations, assertions, variables |
| `Lab` · `LabResult` | Runs a script (or a suite folder) with the real `TestRunner`; the console report, the exchanges, `request(id)` / `response(id)` |
| `Probe` | A request and the values of an expression or path on its response, with the runner's own evaluators |
| `LabIT` | Base of the experiments: connects once per class, skips without a server |
| `FhirPathOnResourcesIT` · `PathsOnJsonAndXmlIT` · `SearchBundlesIT` · `AtCoreProfilesIT` | The pinned experiments |
| `PlaygroundIT` | Tests that print what an expression gives and assert nothing |
| `src/test/resources/logback-test.xml` | The console, and `target/lab-results/wire.log` for the communication logger |

```mermaid
flowchart LR
    it["*IT · PlaygroundIT"] --> lab["Lab · Probe"]
    lab --> ls["LabServer"]
    ls -- "docker compose up" --> hapi[("HAPI + AT Core")]
    lab --> runner["TestRunner (core + fhir-r4)"]
    runner -- HTTP --> hapi
    lab --> res["target/lab-results"]
```

The IDEA run configurations are in `.run/` (folder *Lab*): HAPI up, down, reset, all experiments, playground, `mvn verify`.
