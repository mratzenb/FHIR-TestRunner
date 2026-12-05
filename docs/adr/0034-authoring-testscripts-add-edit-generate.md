# ADR-0034: Creating TestScripts in the workbench – add, edit and generate, always through check and validation

**Status: proposed** (2026-12-05). Part of the [workbench vision](0028-workbench-vision-and-scope.md). Uses
[ADR-0033](0033-fhir-version-and-testscript-encoder.md) and [ADR-0035](0035-validating-testscripts-with-a-local-validator.md).

## Context
The author wants to **add** TestScripts they have, **edit** them, and **generate** new ones. The runner already knows what a
TestScript needs to be runnable: the Load checks of `TestScriptChecks` (an assertion needs an operation before it, ids must
name something, operators must fit their check, …), the read warnings of the version module ("Ignored while reading the
TestScript: …"), and the validation of the TestScript against the base specification
([ADR-0014](0014-author-workflow.md): `--check` does the first two without a server). The lab showed the other thing an author
needs: **what an assertion would decide** on a real response, before it is written – `returned 2 values where one was
expected`, `cannot be compared: only … has a day`, an expression that is an error in this engine.

## Decision
* **A TestScript is a file** in a suite's `Test_Scripts/` (`TestScript-*.json|xml`, what `TestScriptDiscovery` finds). The
  workbench reads and writes only there, under the rules of [ADR-0031](0031-workbench-security.md).
* **The same three checks for everything that enters a suite**, whether added, edited or generated, in this order, each shown
  with its messages and where they point:
  1. *read* – version detection and read warnings (`FhirVersionRegistry.detect`, the version module);
  2. *check* – `TestRunner.check` semantics, the messages that name the place (`Test 'read', action 2: …`);
  3. *validate* – the TestScript against its version's base specification by a validator
     ([ADR-0035](0035-validating-testscripts-with-a-local-validator.md)).
  A TestScript that fails *check* or *validate* cannot be added to the suite; it can be kept as a **draft**. A state of
  *not validated* is allowed and marked in the list, never shown as valid.
* **Add** is import: upload, paste, or point at a file of the workspace. The workbench shows the detected version, the three
  checks and a preview of the file name and place, and writes only after the author confirms. A file that exists is never
  overwritten silently.
* **Edit** is a text editor for the JSON or XML of the file, with a problems panel: parse errors, check messages and validator
  issues, the last placed by the `line` and `col` the validator's OperationOutcome carries (`operationoutcome-issue-line`,
  `-col`). Saving writes the text as it is. A **structured editor** for operations and assertions (forms, on the resource tree
  by element path, never through the model; [ADR-0033](0033-fhir-version-and-testscript-encoder.md)) is a later step (P4).
* **Generate** uses **generators**, an SPI in `testrunner-workbench` found by `ServiceLoader` like the version modules:
  an id, a label, what it needs (an exchange, a server, a resource type) and
  `generate(request) → List<TestScriptDraft>`. A draft is the version-neutral `TestScript` model plus `AuthoringInfo`
  ([ADR-0033](0033-fhir-version-and-testscript-encoder.md)); it is encoded for the chosen version on save. The generators of v1:
  1. **From an exchange** (P2): the request becomes an operation (method, resource type, parameters, `accept`, a body as a
     fixture written to `Example_Instances/<Type>-<id>.json`) and the response **suggests assertions** – the status, the
     content type, `resourceType`, the values of chosen elements, an id kept in a variable. Every suggestion is a check box;
     none is on by default beyond the status; each shows its **preview** (below).
  2. **From a CapabilityStatement** (P4): a smoke TestScript for each resource type and interaction the server declares, using
     the suite's Example Instances where a fixture is needed and saying what it skipped.
  3. **From a profile** (later): an example created, `$validate`d and checked with `validateProfileId`.
  What a generator writes has a `description` that says it was generated, from what and when. There is no other hidden mark.
* **Assertion preview** answers, for an exchange and an assertion (check, operator, expected value), what the runner would
  decide – pass, fail with the engine's message, or error – by the engine's own evaluation. The core gets a small public API for
  it (working name `AssertionPreview`) implemented by the classes the engine already uses (`AssertionEvaluator`, `Operators`,
  `Values`, `PathEvaluator`, the version's `FhirPathEvaluator`); the workbench does not copy a rule. The editor offers it too:
  select an assertion in the text, see its verdict on an exchange.
* **Drafts** live in `<workspace>/.workbench/drafts/` as the model plus `AuthoringInfo` (JSON), so a reload loses nothing, and
  are invisible to the runner. *Save to suite* runs encode, read, check, validate, and writes the file.
* **A generator is deterministic**: the same input gives the same draft. A generator that uses a language model, if one is ever
  added, is a generator like the others – off by default, its output a draft that goes through the same steps, and no server
  data leaves the machine without an explicit setting ([ADR-0031](0031-workbench-security.md)).

## Alternatives
* *Forms only* – cannot hold what the form does not know; a TestScript is a FHIR resource people also write by hand.
* *Generate on the fly in the front end* – a second implementation of a rule in another language; the verdict of an assertion
  would then differ from the runner's.
* *The lab's `LabScript` as the generator* – a Java builder for tests, R4 only, a string-built resource; it is what this replaces.
* *Round trip through the model for editing* – deletes what the runner ignores ([ADR-0033](0033-fhir-version-and-testscript-encoder.md)).
* *Block a TestScript that is not validated* – with no validator at hand the author could not work; the state is visible
  instead.

## Consequences
* The core gets the preview API ([ADR-0029](0029-workbench-modules-and-layering.md)): one place for the semantics of single
  values, typed comparison and incomparable dates, which the lab pins and the UI explains.
* Generators are testable without a UI: input exchange, expected draft, encoded and read back.
* `TestScriptChecks` messages are the text the author sees; improving them improves the CLI as well.
* Open points: the shape of `AssertionPreview` (an assertion record of the model, or a smaller request); whether *check* of a
  draft needs the other files of the suite (fixtures are resolved from the suite's Example Instances); the naming of generated
  files.
