# ADR-0037: External generators – a contract and an adapter per library, for TestScripts and fixtures, before its API is known

**Status: proposed; the contract, the contract kit, the fake generator, the services and the first generator of this repository implemented 2026-12 (P2); no adapter yet** (2026-12-07). Part of the [workbench vision](0028-workbench-vision-and-scope.md). Extends the generators of
[ADR-0034](0034-authoring-testscripts-add-edit-generate.md); uses the IGs of [ADR-0036](0036-implementation-guides-and-profiles-in-the-workbench.md).

## Context
Another project will, in the future, **generate TestScripts and plausible fixtures** for them. It is not part of this repository and
**its API is not known**: it may be a Java library used in process, a command line tool, or a service; it may return HAPI objects, JSON
or XML text, or files; it may be driven by an IG, a profile, a CapabilityStatement or a specification of its own; its fixtures may be
random ("plausible"), so two calls differ; it may take seconds or minutes; it may bring its own HAPI version – and it may one day use a
language model. The workbench has to be built now (P2) in a way that does not have to be redone when the API is known.

[ADR-0034](0034-authoring-testscripts-add-edit-generate.md) has a generator SPI, but it was written for the generators of this
repository, and assumes:
* a **draft is the version-neutral model** plus `AuthoringInfo`. The model "holds the elements the runner executes, not a full copy of
  the resource" ([ADR-0033](0033-fhir-version-and-testscript-encoder.md)): a complete TestScript from another project would lose what the
  runner ignores on its way through it – the reason the workbench never edits through the model;
* a draft has **a fixture written to `Example_Instances/`** as an afterthought, not a set of files that belong together;
* `generate(request)` returns, **at once** and **deterministically**; nothing about progress, cancel, a seed or a time limit;
* the input is an exchange, a server or a resource type; **nothing about IGs** ([ADR-0036](0036-implementation-guides-and-profiles-in-the-workbench.md)).

The rules of the build apply: no HAPI or `org.hl7.fhir` class in `testrunner-workbench` ([ADR-0029](0029-workbench-modules-and-layering.md)),
the core and the CLI free of anything the workbench adds, and a dependency tree that converges ([ADR-0010](0010-build.md)).

## Decision
* **Design the boundary, not the library.** One contract – the generator SPI of ADR-0034, extended here – and **one adapter per
  library** in a module of its own, `testrunner-workbench-generator-<name>`, the only code that knows the library. The library's types
  appear in no service, no API type and no front end. When its API is known, a short ADR records how the adapter binds it (below);
  the workbench does not change.
* **What a generator is told** (`GenerationRequest`), in terms the workbench understands:
  * the **FHIR version** – one the generator declares it supports and a version module is on the class path;
  * the **IGs of the suite, resolved** ([ADR-0036](0036-implementation-guides-and-profiles-in-the-workbench.md)): id, resolved version and the
    location (the cache or a folder). The generator reads the definitions itself; the workbench does not pass StructureDefinitions through
    its API;
  * a **target**, of the kinds the generator declares it accepts: a profile (canonical URL), a resource type, a CapabilityStatement or a
    server profile id, one or more exchanges the author chose;
  * **options** the generator declares – name, type, default, allowed values, description – so the UI renders a form for a library it
    knows nothing about; and a **seed**;
  * the **names already in the suite**, so a result does not collide.
  It gets **no credentials and no URL** of a server. If a generator needs a response, the author chooses an exchange in the explorer and it
  arrives as data ([ADR-0031](0031-workbench-security.md)).
* **What a generator returns** (`GenerationResult`) is **a set of artifacts that belong together**, each a file-to-be, with the text as
  the generator produced it:
  * `TESTSCRIPT` or `FIXTURE`, a suggested name, the FHIR version, JSON or XML, and the **content as text**;
  * for a TestScript, the fixtures it refers to (`fixture.resource.reference`), found among the artifacts or in the suite – the same
    resolution as `ExampleInstanceResolver`;
  * for a fixture, an **expectation**: `valid` (against the profile it claims) or `invalid` with the reason – a fixture for a negative
    test is *meant* to fail, and must not be flagged for it;
  * **provenance** (generator id and version, options, seed, time) and **notes**: what it skipped, what it assumed, which values it
    invented. A result with no notes is a result that says nothing was assumed; the UI shows them next to the artifact.
* **A draft has two forms** (this refines [ADR-0033](0033-fhir-version-and-testscript-encoder.md) and
  [ADR-0034](0034-authoring-testscripts-add-edit-generate.md)):
  * *modelled* – what the generators of this repository produce: the model plus `AuthoringInfo`, encoded on save, **re-targetable** to
    another version;
  * *text* – an artifact as an external generator produced it: **never passed through the model**, of one version, **not re-targetable**.
    Another version means another generation, if the generator supports it.
  Both go through the same steps; the modelled one is encoded first. Nothing the generator wrote is lost on the way to the file.
* **Every artifact goes through the gates of [ADR-0034](0034-authoring-testscripts-add-edit-generate.md)**: *read* (the version
  module), *check* (`TestRunner.check` semantics), *validate* (the base specification,
  [ADR-0035](0035-validating-testscripts-with-a-local-validator.md)) – and a **fixture is validated against the profile it claims**
  (`meta.profile`) with the suite's IGs. "Plausible" is a claim; the validator tests it. A fixture that is rejected is shown *invalid* with the
  issues, unless its expectation says so; a result that does not read is kept as a draft with the reasons. A TestScript whose fixture
  is missing is a problem shown, not a file written.
* **Saving is a visible step, for the whole result**: the list of files with the state of each, TestScripts to `Test_Scripts/`,
  fixtures to `Example_Instances/`, names checked by the rules of [ADR-0031](0031-workbench-security.md) **before** they are shown
  (a name a generator proposes is never used as a path), nothing overwritten without a request that names the file. The `description` of a
  generated TestScript says it was generated, by what and when (ADR-0034); the rest of the provenance is in the draft.
* **Generation is long-running work**: `generate` returns a handle with progress events and `cancel`, runs on a bounded pool with a time
  limit and limits on the number and size of artifacts, like an evaluation ([ADR-0030](0030-workbench-api-and-live-events.md)). One
  generation at a time; a generator that does not return gives a problem, not a hung request.
* **Deterministic or not is declared.** A generator that declares `deterministic: false` is no less welcome; what makes the outcome
  reproducible is the **saved file** and the provenance, not the generator. A seed is passed where the generator takes one.
* **What leaves the machine is declared.** A generator says whether it works locally. One that does not (a language model, a hosted
  service) is **off until the user turns it on**, the setting is visible, and no server data goes to it without that
  ([ADR-0031](0031-workbench-security.md), as ADR-0034 already says for a model).
* **How a library is bound is decided when its API is known**, by these criteria, in this order of preference:
  1. *A process that writes files* (a command line tool producing the runner's layout, `Test_Scripts/` and `Example_Instances/`): the
     adapter starts it from a configured path with arguments built from configuration – as the validator jar, never from request
     input – and reads the folder back as text artifacts. Works for any language, cannot clash on the class path, and the contract is the
     runner's own layout: the lowest common denominator, so it is the first thing to ask of a library.
  2. *A service* the adapter calls (loopback by default, like an attached validator, [ADR-0035](0035-validating-testscripts-with-a-local-validator.md)):
     the same, with a URL; the adapter never starts or stops it.
  3. *A Java library in process*, in the adapter module, **only if its dependency tree converges with the runner's BOMs** (HAPI, Jackson,
     SLF4J); otherwise 1 or 2, or an isolated class loader as a last resort.
  The adapter is **optional**: found by `ServiceLoader` when on the class path, **not in the default executable jar**, added by a
  build profile of `testrunner-workbench-web`. Jars are never loaded from the UI or from a folder at run time: a generator runs in
  the workbench's JVM or beside it with the user's rights, so it is chosen when the application is built.
* **A contract test kit** (`GeneratorContractTest` in the test-jar of `testrunner-workbench`) states what every adapter must do for sample
  requests: each artifact reads with its version module, referenced fixtures are present, names obey ADR-0031, no secret is in a result,
  `cancel` stops it and a limit is honoured. A `FakeGenerator` (in `testrunner-test-support`, next to `FakeValidator`) is its reference
  implementation, so the workbench is built and tested **now**, without the library
  ([ADR-0009](0009-testing.md)). The real library gets an opt-in IT like `RealValidatorIT`, skipped when it is not there.
* **The SPI is provisional** until the first external adapter has shipped; ADR-0034's `List<TestScriptDraft>` becomes a
  `GenerationResult` with a handle, and the generators of this repository adapt trivially.

## Alternatives
* *Wait until the API is known* – the shape of drafts (text, fixtures that belong together), asynchronous generation, the IG input and the
  validation of fixtures is needed in P2; the boundary costs little now and avoids redoing the services later.
* *Call the library from the workbench services directly* – its types, and possibly another HAPI version, leak into a module that must
  have none, and a change of the library breaks the workbench.
* *Make it a plug-in of the runner's core SPI* – the runner executes TestScripts; generating is an authoring concern, and the CLI and the
  images stay free of it ([ADR-0028](0028-workbench-vision-and-scope.md)).
* *Accept files only* – the first binding to prefer, kept as the floor of the contract; but in process offers progress and cancel, and it
  is possible the library has no command line.
* *Pass the library's TestScript through the model* – lossy ([ADR-0033](0033-fhir-version-and-testscript-encoder.md)).
* *Let the library write into the suite* – nothing is written without a visible step ([ADR-0028](0028-workbench-vision-and-scope.md)).
* *Load adapters from a folder of jars* – a class loader, and a plug-in the user can swap for code that runs with their rights.
* *Copy the library into this repository* – it has its own project and life cycle; the adapter is the seam.

## Consequences
* ADR-0034 and ADR-0033 change where they spoke of "a draft": two forms; ADR-0030 gets a `generations` resource with events and cancel;
  ADR-0031 gets rules for what a generator may be given and what it returns; ADR-0029 an optional module and a rule that only an adapter
  depends on a library.
* The built-in generators ([ADR-0034](0034-authoring-testscripts-add-edit-generate.md)) stay small; "from a profile" may be superseded by the
  external generator, and nothing in the workbench depends on which of the two a person uses.
* Fixtures become first-class in authoring: they are validated against the suite's IGs, so ADR-0036 is a prerequisite for the useful part of
  this ADR – and the management of fixtures in general, which is the most important part of authoring after evaluation and still to be
  designed ([ADR-0034](0034-authoring-testscripts-add-edit-generate.md#fixture-management-important-to-design-before-p2)), is where a
  generator's fixtures land.
* A new public contract to keep stable, deliberately marked provisional.
* Open points: which binding the library allows; whether it needs the explorer's exchanges or reads a CapabilityStatement itself; how its
  fixtures relate to the examples an IG ships; the licence of the library and its place in the notices of the jar
  ([ADR-0020](0020-published-images.md)); whether the draft store keeps several results of one generator for comparison.

## Update 2026-12: P2 – the contract, the kit and the services
Built, without the library, as the ADR intended – **no adapter module exists**, because no API is known; every adapter will be one more extension of the kit.

* **`testrunner-workbench-generator-api`** is a module of its own ([ADR-0029 update](0029-workbench-modules-and-layering.md#update-2026-12-p2--the-generator-api-module-and-the-authoring-packages)):
  `Generator` (`info`, `configure(settings)`, `generate(request, context)`), `GeneratorInfo` (id, label, version, accepted target kinds, FHIR versions, **declared options**, `deterministic`, `local`),
  `GenerationRequest` (version, the suite's IGs as locations, target, options, seed, the names already in the suite – and nothing else: no credential, no URL), `Target` (`profile`, `resource-type`,
  `capability-statement`, `server`, `exchange` with `ExchangeData`), `GenerationResult` (artifacts that belong together and notes), `Artifact` (`TESTSCRIPT` or `FIXTURE`, name, version, JSON or XML,
  **the text as produced**, an expectation `valid`/`invalid` with a reason, notes), `GenerationContext` (progress, cancelled, the limits), `ArtifactNames` (the rules of ADR-0031). A TestScript is the
  text the generator wrote – never passed through the model.
* **The contract test kit** (`GeneratorContractTest`, in the test-jar): the info is complete and consistent; every artifact is JSON or XML as it says and its name obeys the rules; a TestScript **reads
  with its version module and passes the checks of a run with its fixtures among the artifacts**; no credential in a result; a generator that is cancelled does no work; **the limits are honoured**
  (within them, or a `GenerationException`); progress is within 0 and 1; a deterministic generator repeats itself. `FakeGenerator` is its reference; **the kit already found a defect** –
  the first version of the `exchange` generator ignored the limit of artifacts.
* **`Generators`** lists the workbench's own and the adapters of `ServiceLoader`, hands each its settings once, cuts its FHIR versions to those with a module, and refuses one that is not local until
  `workbench.generators.<id>.enabled=true`. **`Generations`** runs one at a time on a thread of its own: `start` answers at once, progress and events (with replay by sequence number), `cancel`
  (flag and interrupt), a time limit after which it is failed, limits on the number and size of artifacts, a result with a credential of the workbench thrown away. **`Drafts`** keeps the result
  with its provenance (generator and version, options, seed, target in words, notes), makes every name safe and unique (the original is said), and saves the whole result ([ADR-0034 update](0034-authoring-testscripts-add-edit-generate.md)).
* **Simplified:** a draft holds text only (no re-targeting, see [ADR-0033](0033-fhir-version-and-testscript-encoder.md)); a request names one exchange for the generator of this repository; the target kinds
  `profile`, `capability-statement` and `server` exist in the contract and the API, and no generator of this repository takes them yet.
* **Open as before:** which binding the library allows; the build profile of the web module that puts an adapter on the class path; the licence of the library in the notices.

## Update 2026-12: P4 – the target kind `capability-statement` is taken
`Target` has a `text`, set by `Target.capabilityStatement(text)`, and the contract test kit stubs the Example Instances a request names (`existingNames`), so a generator that uses the suite's fixtures is held
to the contract. The second built-in generator of this repository, `capability` ([ADR-0034](0034-authoring-testscripts-add-edit-generate.md)), passes the kit like `exchange` and the fake one do. The kinds `profile` and `server`
are still taken by no generator here.
