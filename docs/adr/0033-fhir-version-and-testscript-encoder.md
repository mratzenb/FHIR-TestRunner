# ADR-0033: FHIR version in the workbench – chosen and shown, a TestScript encoder per version, no round trip through the model

**Status: accepted**, implemented 2026-12 (written 2026-12-05, revised 2026-12-07). Part of the [workbench vision](0028-workbench-vision-and-scope.md). Extends
[ADR-0005](0005-fhir-version-mapping.md).

## Context
A FHIR version appears in six places the workbench touches: the **server** (`CapabilityStatement.fhirVersion`), the
**TestScript** (R4 and R5 differ: operation codes, element names, `destination`), the **FHIRPath engine** (an engine per
version; the lab found that the HAPI engines of R4 and R5 reject `ofType`, and that R4 and R5 differ in what `Patient.text.div`
gives), the **validator** (a server is started for one version,
`-version`, [ADR-0011](0011-validator-server-mode.md)), the **IGs** (a package is bound to a FHIR version: AT Core R4 and R5 are
two packages, [ADR-0036](0036-implementation-guides-and-profiles-in-the-workbench.md)) and the **target of a generated
TestScript** (and of its fixtures).

Today the runner detects the version of each TestScript, or takes the one a suite pins (`fhir-version: AUTO|R4|R5`); version
modules register through `ServiceLoader` ([ADR-0005](0005-fhir-version-mapping.md)); R6 is a new module. The runner can **read**
TestScripts into the version-neutral model and **write** TestReports (`FhirVersionSupport.testReport`, by element name in
`fhir-hapi`), but it cannot write a TestScript. And the model "holds the elements the runner executes, not a full copy of the
resource": it has no `status`, no `description`, no `publisher` – elements a valid TestScript needs or a person wants to keep.

## Decision
* **The version is explicit state, never a silent guess.** A server profile has a `fhirVersion` (detected by *Check* from the
  CapabilityStatement, 4.0.1 → R4, 5.0.0 → R5; may be set by hand). A suite keeps its `fhir-version` (`AUTO` or pinned). An **IG
  entry** has the version of its package (`fhirVersions` of `package.json`), or the one declared for a folder or a file. A draft
  TestScript has a target version chosen when it is created: the suite's pinned version, else the selected server's, else the
  newest available, and always shown. The choice offers exactly the versions that have a module on the class path
  (`FhirVersionRegistry.versions()`) **and**, for a generator, that the generator declares
  ([ADR-0037](0037-external-generators.md)); an R6 module makes R6 appear without a change to the workbench.
* **A mismatch is shown, not blocked.** An R5 TestScript against an R4 server, an R4 IG in an R5 suite, or a validator for R4 asked
  about R5, gets a visible warning; the engine's behaviour does not change.
* **A TestScript encoder is a port next to the reader.** `FhirVersionSupport` gets
  `writeTestScript(TestScript, AuthoringInfo)` returning a `Body` (JSON), a default method that throws
  `UnsupportedOperationException` like `testReport` does. `fhir-hapi` implements it once, by element name through `FhirTerser`
  as `TestReportEncoder` does, with the differences between versions in the existing `TestScriptDialect`s. `AuthoringInfo`
  carries what the model lacks and a valid resource needs: `status`, `date`, `description`, `publisher`, and a default `url`
  and `name` when the draft has none.
* **The encoder is checked against the reader.** For every TestScript it writes, `read(write(T))` equals `T` – a test in
  `R4SupportTest` and `R5SupportTest` over the sample TestScripts and over what each generator produces. What a version cannot
  express is a `TestScriptFormatException` that names the element, not a silent drop.
* **Editing never goes through the model.** The model is lossy, so reading a file into it and writing it back would delete what
  the runner ignores. The file (JSON or XML text) is the artifact; the text editor edits text, and a later structured editor
  ([ADR-0034](0034-authoring-testscripts-add-edit-generate.md)) edits the resource tree by element path. The encoder is for
  **generation** only: a new TestScript from a **modelled** draft. What an external generator produces is a **text draft**: it is
  read, checked and validated as it is and never encoded from the model ([ADR-0037](0037-external-generators.md)).
* **A modelled draft is version-neutral until it is saved.** It lives as the model plus `AuthoringInfo`, so it can be
  **re-targeted** to another version (re-encoded); a construct the other version lacks is reported. A **text draft** is of one
  version from the start and cannot be re-targeted; another version is another generation. Once saved either is a file of one
  version.
* **No conversion of existing TestScripts between versions** in v1: the versions differ in meaning, not only in names, and HAPI's
  converters would be lossy in a place where a quiet loss is the thing the runner exists to prevent.
* **The explorer evaluates with the version of the server profile** (or the one the author picks for a pasted body):
  `FhirVersionRegistry.get(version).fhirPath()`. The UI shows **notes** next to an expression that a version's engine is known
  to handle in a surprising way (`ofType(...)` in the HAPI R4 and R5 engines; `Patient.text.div` in R5; JSONPath functions; a
  prefixed XPath). The notes are data
  with a link to the test that pins them, taken from the [lab](0027-server-lab-module.md)'s findings; they are not a second
  evaluator.
* **The validator is chosen by version** ([ADR-0035](0035-validating-testscripts-with-a-local-validator.md)): a TestScript is
  validated by a validator for its version, or reported as not validated. A profile is looked up in the IGs of the suite, which
  have a version of their own ([ADR-0036](0036-implementation-guides-and-profiles-in-the-workbench.md)).

## Alternatives
* *R4 only in the UI* – R5 TestScripts exist, and the version modules are the point of ADR-0005.
* *Detect the version of a server and use it silently* – a server that reports a version it does not speak, or a TestScript the
  author wants in another version, would be wrong with no way to see why.
* *Write TestScripts from string templates (as the lab does)* – fine for tests, brittle for a UI that must produce every
  construct of two versions.
* *Round-trip existing TestScripts through the model to edit them as forms* – deletes what the runner ignores; rejected.
* *Convert with HAPI's version converters* – lossy for TestScript, where R5 changed the meaning of elements.

## Consequences
* An additive change to `core.spi` and the first thing the version modules gain since the reader: the encoder, with its
  round-trip tests, comes in phase P0 ([ADR-0028](0028-workbench-vision-and-scope.md)) and is usable without a UI.
* Generating exposes gaps of the model (what an `Operation` or `Assertion` cannot say yet); each gap is fixed in the model and
  both mappers, with the engine untouched. A text draft does not meet them – but the runner's reader still decides what it can
  execute, and what it ignores is shown as a read warning.
* The notes need an owner: when a HAPI release changes a quirk, the lab test fails and the note goes with it.
* Open points: XML output (JSON first); whether `AuthoringInfo` should be part of the model one day.

## Update 2026-12: the encoder (P0)
`FhirVersionSupport.writeTestScript(TestScript, AuthoringInfo)` exists, implemented once in `fhir-hapi` (`TestScriptEncoder`) for R4
and R5, JSON only. As decided, with these details:

* `AuthoringInfo(status, date, description, publisher, url, name)` is in `core.spi`; `url` and `name` are defaults used only where the
  model has none. `TestScript.name` is required in both versions and `TestScript.url` in R4 (`TestScriptDialect.requiresUrl()`); a
  TestScript that lacks them without a default is a `TestScriptFormatException`.
* `TestScriptDialect` gets `hasStopTestOnFail()` (R5): `stopTestOnFail` is written always in R5, and writing one that is `true` in R4
  is an error that names the assertion. Other errors the same way: a code the version's enumeration lacks (`response: badRequest`,
  `operator: manualEval` in R4), an assertion in the teardown, a fixture that refers to a contained resource (`#id`) – the model does
  not hold contained resources, so it would be a dangling reference.
* The model's `fhirVersion` is not checked: writing a model of one version with the module of another **re-targets** it, which is
  what a modelled draft is for. Constructs that the target lacks are the errors above.
* HAPI writes the id of a primitive element only if it also has an extension, which `TestScript.profile` has in R5 (`_profile[n].id`,
  what `validateProfileId` refers to); the encoder completes the JSON with `_profile`. Without it the round trip lost every profile id.
* The test is `read(write(t)) == t` for every sample TestScript of R4 (`testdata/r4`, `samples`, `several-servers`) and of R5, and for
  a TestScript built with every check, operation, fixture, variable, capability and destination (`R4SupportTest`, `R5SupportTest`).
* Found and fixed: the model's `TestScript.id` was HAPI's `TestScript/<id>`; it is the logical id now.

## Update 2026-12: P1 – the explorer's version, and the notes
The explorer evaluates and previews with **the version of the exchange's server profile**, else the newest that has a module, or the
one picked for the request; a version without a module is a `validation` problem that lists the available ones. A mismatch is shown, not
blocked: *Check* of a server warns when the profile and the server differ and when a suite is pinned to another version than the
server; *Check* of an IG when the entry or a suite names another version than the IG's; `suiteProblems` when IGs and suite differ.
**The notes** are data, `workbench/evaluation-notes.json` in `testrunner-workbench`: `ofType(...)` rejected by the HAPI engines of R4
and R5, `Patient.text.div` without a value in R5, several values where one was expected, a JSONPath function that finds nothing, an XPath
with a prefix that finds nothing, `string-length` on a FHIR XML element. Each has a pattern, the versions, when it applies (always, only
if nothing or several values were found), the text and **the tests that pin it** (`pinnedBy`, shown with the note). `ofType` and the
narrative are pinned in the version modules' tests as well; the others in the lab.

## Update 2026-12: P2 – the encoder in use, and the version of a draft
* The generator `exchange` writes its TestScript with `FhirVersionSupport.writeTestScript` and `AuthoringInfo` (status `draft`, the date, a description that
  says what generated it from which exchange and when, a `urn:workbench:testscript:<slug>` url and a name). The generated text is read back by the version's
  reader and passes the runner's checks – the contract kit asserts it for every sample, for R4 and R5.
* **Simplification of the two forms of a draft:** a draft is stored as the *text* of its artifacts, for the workbench's own generator too – the modelled
  TestScript is encoded when it is generated, not kept as a model. What this costs is **re-targeting** a draft to another FHIR version, which would need the model:
  not implemented; another version is another generation (the generator is deterministic, the request is in the draft). Nothing else of the ADR changes: editing
  never goes through the model, and a text draft is never re-encoded.
* **The version of a TestScript in the workbench** is the suite's pin, else the detection of the runner (`FhirVersionRegistry.detect`: where a TestScript reads in
  several versions, **the newest** – a sample written in R4 elements only is R5 in an `AUTO` suite, as it is in a run); of a fixture, that of the TestScripts that use
  it, else the suite's pin, else the newest ([ADR-0038](0038-fixture-management-in-the-workbench.md)); of a draft, chosen at generation and shown.

## Update 2026-12: P4 – the structured editor edits the text
As this ADR said, the editor for operations and assertions works on the text by the path of an element and does not go through the model. Where an element has a different shape in R4 and R5 the schema says so per
version – the response codes of `assert.response` differ (`bad`, `unprocessable` in R4; `badRequest`, `unprocessableContent` and more in R5), which the pin tests of `TestScriptStructure` found. The operation type is
a Coding of `http://terminology.hl7.org/CodeSystem/testscript-operation-codes` in both, as the encoder writes it.
