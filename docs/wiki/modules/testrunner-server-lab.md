# testrunner-server-lab

[Home](../README.md) › [Modules](README.md) › testrunner-server-lab

A playground and test bed against **real FHIR servers**: HAPI FHIR R4 and R5 with the HL7 AT Core profiles, experiments with
FHIRPath, JSONPath and XPath on their responses – each on both versions – and the communication log of every exchange. Test
code only; nothing depends on it. The guide is [Server lab](../server-lab.md), the decisions are in
[ADR-0027](../../adr/0027-server-lab-module.md).

## Layout

Like [test-support](testrunner-test-support.md), the code is in `src/test/java` (package `at.hl7.testing.runner.lab`);
the main jar is empty. Its dependencies (core, fhir-r4, fhir-r5, test-support, JUnit, AssertJ, Logback) are all in test scope.

| File | What it is |
|---|---|
| `docker-compose.yml` | HAPI v8.12.0-1 for R4 (`hapi`, port 8090) and R5 (`hapi-r5`, 8091), each with the AT Core package built from `testdata/r4/Profiles` or `testdata/r5/Profiles` |
| `LabServer` | Which server per FHIR version (`lab.fhir-base-url`, `lab.r5.fhir-base-url`, else the lab's), is it there, does it speak that version and know AT Core, start it with `docker compose` if not (and remove what this run started); skips the tests of that version with the reason otherwise |
| `LabServerMain` | `up`, `down`, `reset`, `status`, optionally with versions (`up R5`) – behind the IDE run configurations |
| `LabVersions` · `EachVersion` | The versions the lab runs on (`lab.versions`, default `R4,R5`) and the annotation that runs a test class once per version |
| `LabScript` | A compact builder for a TestScript without a version of its own: fixtures, operations, assertions, variables; written as R4 or R5 JSON (`toJson(FhirVersion)`) |
| `Lab` · `LabResult` | Runs a script (or a suite folder) with the real `TestRunner` as the version of its server; the console report, the exchanges, `request(id)` / `response(id)` |
| `Probe` | A request and the values of an expression or path on its response, with the runner's own evaluators of the version |
| `Examples` | Example resources the lab writes itself, the same for both versions (an AT Core Patient that breaks its profile) |
| `LabIT` | Base of the experiments: runs the class once per version, connects once per run, skips without a server |
| `FhirPathOnResourcesIT` · `PathsOnJsonAndXmlIT` · `SearchBundlesIT` · `AtCoreProfilesIT` | The pinned experiments, on R4 and R5 |
| `PlaygroundIT` | Tests that print what an expression gives, once per version, and assert nothing |
| `LabScriptTest` · `LabVersionsTest` | Unit tests (surefire, no server): what `LabScript` writes for each version, the choice of versions |
| `src/test/resources/logback-test.xml` | The console, and `target/lab-results/wire.log` for the communication logger |

```mermaid
flowchart LR
    it["*IT · PlaygroundIT<br/>once per version"] --> lab["Lab · Probe"]
    lab --> ls["LabServer"]
    ls -- "docker compose up" --> hapi[("HAPI R4 + AT Core<br/>HAPI R5 + AT Core")]
    lab --> runner["TestRunner (core + fhir-r4 + fhir-r5)"]
    runner -- HTTP --> hapi
    lab --> res["target/lab-results/r4 · r5"]
```

The IDEA run configurations are in `.run/` (folder *Lab*): HAPI up, down, reset, all experiments, playground, `mvn verify`; they
cover both versions (`-Dlab.versions=R5` in the VM options limits one).
