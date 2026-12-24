# testrunner-workbench-generator-api

[Home](../README.md) › [Modules](README.md) › testrunner-workbench-generator-api

The **contract of a generator** of TestScripts and fixtures ([ADR-0037](../../adr/0037-external-generators.md), phase P2 of the
[workbench](testrunner-workbench.md)): plain Java, no Spring, no HTTP, none of the workbench's services. It depends on
`testrunner-core` only (`FhirVersion`, `ContentFormat`). **Provisional** until the first external adapter has shipped.

*Why a module of its own:* an adapter of another project's library depends on this contract and on that library – not on the services
and the validator adapters behind `testrunner-workbench`. The contract is the one interface that is kept stable for people outside this
repository, and the rule "only an adapter knows its library" is checked by `WorkbenchArchitectureTest`.

## What is in it (package `workbench.generator`)

| Type | |
|---|---|
| `Generator` | `info()`, `configure(settings)` (once, before the first generation), `generate(request, context)` |
| `GeneratorInfo`, `GeneratorOption` | id, label, version, the target kinds and FHIR versions it accepts, whether it is deterministic and local, and its **declared options** (`STRING`, `TEXT`, `BOOLEAN`, `INTEGER`, `CHOICE`) – the workbench draws the form from them, nothing generator-specific in the front end |
| `GenerationRequest` | FHIR version, the suite's IGs as `IgLocation`s, the `Target`, option values, a seed, the names already in the suite. **No credential and no URL of a server.** |
| `Target`, `TargetKind`, `ExchangeData` | what to generate for: `profile`, `resource-type`, `capability-statement` (its `text`, set by `Target.capabilityStatement(text)`), `server`, `exchange` (the request and response as data, the path relative to the base, secrets masked) |
| `GenerationResult`, `Artifact`, `ArtifactKind`, `Expectation` | artifacts that belong together and notes; an artifact is a `TESTSCRIPT` or a `FIXTURE` with a name, a version, JSON or XML, **the text as produced** (never passed through the model), and for a fixture whether it is meant to be `valid` or `invalid` – with the reason |
| `GenerationContext` | `checkCancelled()`, `progress(message, fraction)`, `maxArtifacts()`, `maxArtifactCharacters()` |
| `GenerationException`, `GenerationCancelledException` | the message tells the author what to change; cancelling is not a failure |
| `ArtifactNames` | the rules for a file name of ADR-0031 (a name is never a path), shared by the workbench and by a generator that wants to propose safe names |

## The contract test kit (test-jar)

`GeneratorContractTest` is an abstract JUnit class. **Every generator passes it** – the workbench's own `ExchangeGenerator` and `CapabilityGenerator`, the `FakeGenerator`
and each adapter:

```java
class MyAdapterTest extends GeneratorContractTest {
    @Override protected Generator generator() { return new MyAdapter(); }
    @Override protected List<GenerationRequest> sampleRequests() { return List.of(/* one per kind and FHIR version it accepts */); }
}
```

It checks that the info is complete and consistent; that every sample is one the generator declares it accepts; that every artifact is JSON or XML
as it says and its name obeys the rules; that a TestScript **reads with its version module and passes the checks of a run with its fixtures
among the artifacts** (the `TestScriptInspector` of the core); that no credential is in a result; that a cancelled generator does no work; that
**the limits are honoured** (within them, or a `GenerationException`); that progress stays within 0 and 1; and that a deterministic generator
repeats itself. The kit needs `testrunner-fhir-r4` and `-r5` in the test scope of the adapter's POM.

`FakeGenerator` is the reference implementation and the double for the workbench's tests of generations and drafts (a number of fixtures, a delay,
a failure, a fixture meant to be invalid). It is in the test-jar, not in `testrunner-test-support`, because that module
does not depend on the core and the fake implements a contract of the workbench.

## Adding an adapter

1. A module `testrunner-workbench-generator-<name>` that depends on this module, `testrunner-core` and its library – nothing of `testrunner-workbench`.
2. An implementation of `Generator`, registered in `META-INF/services/at.hl7.testing.runner.workbench.generator.Generator`.
3. A test that extends `GeneratorContractTest`.
4. Put the module on the class path of `testrunner-workbench-web` (a build profile, still to be decided: [ADR-0037](../../adr/0037-external-generators.md)).
   If it does not work on this machine only (a service, a download), it stays **off until** `workbench.generators.<id>.enabled=true`.

No adapter exists yet: the API of the library to adapt is not known, and the contract has been proven only against the fake and the generator of this
repository.

## Tests

`FakeGeneratorTest` (the kit plus the fake's own behaviour), `ArtifactNamesTest` (the name rules, including the hostile ones), `GeneratorOptionTest`.

See also: [testrunner-workbench](testrunner-workbench.md) (`Generators`, `Generations`, `Drafts` run a generator), [extending](../extending.md).
