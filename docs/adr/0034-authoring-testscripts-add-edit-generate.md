# ADR-0034: Creating TestScripts in the workbench – add, edit and generate, always through check and validation

**Status: proposed; the assertion preview (P1) and add, edit, check, validate, generate from an exchange and drafts (P2) implemented 2026-12** (2026-12-05, revised 2026-12-07). Part of the [workbench vision](0028-workbench-vision-and-scope.md). Uses
[ADR-0033](0033-fhir-version-and-testscript-encoder.md), [ADR-0035](0035-validating-testscripts-with-a-local-validator.md) and
[ADR-0036](0036-implementation-guides-and-profiles-in-the-workbench.md); the external generators are
[ADR-0037](0037-external-generators.md).

> **Done – fixture management is [ADR-0038](0038-fixture-management-in-the-workbench.md).** *(Was: do not forget when P2 starts.)* Next to evaluating assertions against a real response, the
> management of **fixtures** is the most important part of writing TestScripts, and this ADR so far treats it only as a by-product of
> generation. It needs its own design, **an ADR of its own before P2 is implemented**; what it has to cover is collected in
> [Fixture management](#fixture-management-important-to-design-before-p2) at the end of this page.

## Context
The author wants to **add** TestScripts they have, **edit** them, and **generate** new ones. The runner already knows what a
TestScript needs to be runnable: the Load checks of `TestScriptChecks` (an assertion needs an operation before it, ids must
name something, operators must fit their check, …), the read warnings of the version module ("Ignored while reading the
TestScript: …"), and the validation of the TestScript against the base specification
([ADR-0014](0014-author-workflow.md): `--check` does the first two without a server). The lab showed the other thing an author
needs: **what an assertion would decide** on a real response, before it is written – `returned 2 values where one was
expected`, `cannot be compared: only … has a day`, an expression that is an error in this engine.

Two things come on top. The **profiles** a TestScript and its fixtures refer to are not fixed: IGs are added by the tester
([ADR-0036](0036-implementation-guides-and-profiles-in-the-workbench.md)), so authoring must find out whether a profile exists in the
suite's IGs, not assume it. And **generators of other projects** will deliver TestScripts *and* fixtures, in forms and with an API
that are not known yet ([ADR-0037](0037-external-generators.md)); the SPI below must not be shaped by the three generators of this
repository alone.

## Decision
* **A TestScript is a file** in a suite's `Test_Scripts/` (`TestScript-*.json|xml`, what `TestScriptDiscovery` finds). The
  workbench reads and writes only there, under the rules of [ADR-0031](0031-workbench-security.md).
* **The same checks for everything that enters a suite**, whether added, edited or generated, in this order, each shown
  with its messages and where they point:
  1. *read* – version detection and read warnings (`FhirVersionRegistry.detect`, the version module);
  2. *check* – `TestRunner.check` semantics, the messages that name the place (`Test 'read', action 2: …`);
  3. *validate* – the TestScript against its version's base specification by a validator
     ([ADR-0035](0035-validating-testscripts-with-a-local-validator.md));
  4. *profiles* – every profile the TestScript names (`TestScript.profile`, what `validateProfileId` refers to) is **defined by an IG
     of the suite**, else the finding says so and where another IG of the workspace defines it
     ([ADR-0036](0036-implementation-guides-and-profiles-in-the-workbench.md)); and every **fixture** is validated against the profile
     it claims, with the suite's IGs, unless it is marked as meant to be invalid.
  A TestScript that fails *check* or *validate* cannot be added to the suite; it can be kept as a **draft**. A state of
  *not validated* is allowed and marked in the list, never shown as valid. A profile no IG defines is shown as such – the run would
  make it an `error` – and does not by itself keep the file out.
* **Add** is import: upload, paste, or point at a file of the workspace. The workbench shows the detected version, the checks
  and a preview of the file name and place, and writes only after the author confirms. A file that exists is never
  overwritten silently.
* **Edit** is a text editor for the JSON or XML of the file, with a problems panel: parse errors, check messages and validator
  issues, the last placed by the `line` and `col` the validator's OperationOutcome carries (`operationoutcome-issue-line`,
  `-col`). Saving writes the text as it is. A **structured editor** for operations and assertions (forms, on the resource tree
  by element path, never through the model; [ADR-0033](0033-fhir-version-and-testscript-encoder.md)) is a later step (P4).
* **Generate** uses **generators**, an SPI in `testrunner-workbench` found by `ServiceLoader` like the version modules: an id, a
  label, what it accepts (targets, FHIR versions), the **options** it declares, whether it is deterministic and whether it works
  locally, and `generate(request)`. The request carries the version, the **IGs of the suite**
  ([ADR-0036](0036-implementation-guides-and-profiles-in-the-workbench.md)), a target (an exchange, a profile, a resource type, a
  CapabilityStatement), the options and a seed. The answer is a **`GenerationResult`: a set of artifacts that belong together** –
  TestScripts and the fixtures they refer to – returned through a handle with progress and cancel, as
  [ADR-0037](0037-external-generators.md) decides. A draft is a **modelled** draft (the version-neutral `TestScript` model plus
  `AuthoringInfo`, [ADR-0033](0033-fhir-version-and-testscript-encoder.md), encoded for the chosen version on save) or a **text**
  draft (the artifact as an external generator wrote it, never through the model). The generators of this repository:
  1. **From an exchange** (P2): the request becomes an operation (method, resource type, parameters, `accept`, a body as a
     fixture written to `Example_Instances/<Type>-<id>.json`) and the response **suggests assertions** – the status, the
     content type, `resourceType`, the values of chosen elements, an id kept in a variable. Every suggestion is a check box;
     none is on by default beyond the status; each shows its **preview** (below).
  2. **From a CapabilityStatement** (P4): a smoke TestScript for each resource type and interaction the server declares, using
     the suite's Example Instances where a fixture is needed and saying what it skipped.
  3. **From a profile** (later): an example created from a profile **of an IG of the suite**, `$validate`d and checked with
     `validateProfileId`. Whichever IGs the tester has added, it works the same; the external generator
     ([ADR-0037](0037-external-generators.md)) may do this better, and nothing else depends on which of them is used.
  What a generator writes has a `description` that says it was generated, from what and when. There is no other hidden mark.
* **Assertion preview** answers, for an exchange and an assertion (check, operator, expected value), what the runner would
  decide – pass, fail with the engine's message, or error – by the engine's own evaluation. The core gets a small public API for
  it (working name `AssertionPreview`) implemented by the classes the engine already uses (`AssertionEvaluator`, `Operators`,
  `Values`, `PathEvaluator`, the version's `FhirPathEvaluator`); the workbench does not copy a rule. The editor offers it too:
  select an assertion in the text, see its verdict on an exchange.
* **Drafts** live in `<workspace>/.workbench/drafts/` – a modelled draft as the model plus `AuthoringInfo` (JSON), a text draft as
  its artifacts as they are, with the provenance and the request – so a reload loses nothing, and are invisible to the runner.
  *Save to suite* runs encode (modelled drafts), read, check, validate, and writes the files: **the whole result at once**, after the
  author has seen the list of files and the state of each.
* **A generator may be non-deterministic; the saved file is the record.** A built-in generator is deterministic: the same input
  gives the same draft. One of another project may use random data, so it declares it, takes a seed where it can, and the draft
  keeps generator, version, options and seed. A generator that uses a language model, if one is ever added, is a generator like
  the others – off by default, its output a draft that goes through the same steps, and no server data leaves the machine without
  an explicit setting ([ADR-0031](0031-workbench-security.md)).

## Alternatives
* *Forms only* – cannot hold what the form does not know; a TestScript is a FHIR resource people also write by hand.
* *Generate on the fly in the front end* – a second implementation of a rule in another language; the verdict of an assertion
  would then differ from the runner's.
* *The lab's `LabScript` as the generator* – a Java builder for tests, R4 only, a string-built resource; it is what this replaces.
* *Round trip through the model for editing* – deletes what the runner ignores ([ADR-0033](0033-fhir-version-and-testscript-encoder.md)).
* *Block a TestScript that is not validated* – with no validator at hand the author could not work; the state is visible
  instead.
* *An SPI shaped by the generators of this repository only* (a list of modelled drafts, returned at once) – the generator of another
  project delivers whole TestScripts and fixtures, takes time and is not deterministic; the model would lose what the runner ignores
  ([ADR-0037](0037-external-generators.md)).
* *Block a TestScript whose profile no IG defines* – the author may be about to add the IG; the finding is shown and the run
  reports the `error`.

## Consequences
* The core gets the preview API ([ADR-0029](0029-workbench-modules-and-layering.md)): one place for the semantics of single
  values, typed comparison and incomparable dates, which the lab pins and the UI explains.
* Generators are testable without a UI: input exchange, expected draft, encoded and read back; for any generator the contract test
  kit and the `FakeGenerator` of [ADR-0037](0037-external-generators.md).
* `TestScriptChecks` messages are the text the author sees; improving them improves the CLI as well.
* Open points: the shape of `AssertionPreview` (an assertion record of the model, or a smaller request); whether *check* of a
  draft needs the other files of the suite (fixtures are resolved from the suite's Example Instances); the naming of generated
  files; how a deliberately invalid fixture is marked in the file (an expectation in the draft only, or something the runner can
  also read).

## Fixture management (important, to design before P2)
**Why this is here.** A TestScript is only as good as the resources it sends and compares: the Example Instances. Writing a new
TestScript is mostly choosing, creating, checking and wiring fixtures, and the runner has more rules around them than any other
element ([fixtures](../wiki/fixtures.md), [ADR-0012](0012-reference-rewriting.md)). Add, edit and generate above deal with the
TestScript file; none of them says how the author **manages the fixtures**. That is the gap this note keeps open. It is **not
decided yet** – the list is what the design (its own ADR, with an API resource and a service, before P2 starts) has to answer, taken
from what the runner does today:

* **Where a fixture lives and what finds it.** An Example Instance (`Example_Instances/<Type>-<id>.json|xml`, one of the reference
  spellings `ExampleInstanceResolver` accepts: `Patient/Example`, `Patient-Example.html`, an absolute URL) or a `contained`
  resource (`#id`, in the format of the TestScript). Browse, create, import, edit and delete the fixtures of a suite, under the
  file rules of [ADR-0031](0031-workbench-security.md); show for every `fixture.resource.reference` the file it resolves to, and the
  `Load` error ("no file", "no contained resource") **before** a run.
* **Who uses what.** For each fixture the TestScripts and the actions that use it (`sourceId`, `targetId`, `compareToSourceId`,
  `minimumId`, `variable.sourceId`); fixtures nobody uses; references that point to a fixture that does not exist. Deleting,
  renaming or changing the id of a fixture shows what breaks first.
* **Lifecycle, said in the UI.** `autocreate` and `autodelete` per fixture and what they do (created before the setup, deleted
  after the teardown, on **each** server of a TestScript with several, [ADR-0019](0019-several-servers.md)); the dependency order of
  fixtures that reference each other, the warning about a fixture sent before the one it references, and the cycle that is a Setup
  `error` – all found while writing, from the same rules as the runner (`TestScriptChecks`), not copied.
* **What the runner does beyond the specification.** Reference rewriting (`execution.rewrite-references`) and placeholders in
  fixture resources are conveniences of this runner. A fixture or TestScript that depends on them is shown as such, with the
  portable alternatives (an id chosen by the author through `update`; a variable) and the way to test it (`rewrite-references=none`).
* **Validity of a fixture.** Validated against the profile it claims, with the suite's IGs
  ([ADR-0036](0036-implementation-guides-and-profiles-in-the-workbench.md), [ADR-0035](0035-validating-testscripts-with-a-local-validator.md));
  a fixture meant to be invalid (the negative example of the AT Core suite) is marked as meant, never "fixed" silently, and the mark
  decides what the check reports (open point above).
* **A fixture has a FHIR version.** R4 and R5 need a file each, and the workbench converts nothing
  ([ADR-0033](0033-fhir-version-and-testscript-encoder.md); an experiment of the lab that uses a file of `testdata` needs it in both
  `r4` and `r5`). A
  fixture of another version than its TestScript is a finding.
* **Where fixtures come from.** From an exchange (the body of a request or response, with a visible decision about what server-assigned
  content – `id`, `meta.versionId`, `lastUpdated` – is dropped), from a generator ([ADR-0037](0037-external-generators.md); the
  fixtures of a result arrive as managed fixtures, with provenance), from an IG's examples, by hand. One list, one set of checks.
* **The result of a run feeds back.** A fixture that a server rejected on `autocreate` (`Setup` `error`, the request id and status) is
  one click from the fixture and the exchange that failed.

When this is designed, the decision goes into its own ADR; the phase table of
[ADR-0028](0028-workbench-vision-and-scope.md) already names it as part of P2.

## Update 2026-12: P1 – the assertion preview in the explorer
*Assertion preview* is in the explorer (`Explorer.preview`, `POST /explore/assertion-previews`), and answers the open point about its
shape: the request is **the JSON of `test.action.assert` of the version**, which is wrapped into a TestScript of that version, read by
the version's reader (so what is accepted is what the runner accepts, and what it ignores is said) and decided by `AssertionPreview` –
`pass`, `fail` with the engine's message, `error`, or a pass with a warning. An assertion with a variable (`${id}`) is an `error` that
says a run supplies it; `validateProfileId` is *not validated* until the explorer has a validator (P2). Fixtures to refer to
(`sourceId`) are not offered yet. The page tries an assertion as it is typed, against the response of the last request.

## Update 2026-12: P2 – add, edit, check, validate, generate from an exchange
Implemented as decided (`TestScripts`, `TestScriptChecker`, `Drafts`, `ExchangeGenerator`, `Suggestions`), with these details and answers to the open points:

* **The gates, in the order of the ADR, with their words.** *Read* (the version and what the version module ignored), *check* (the messages of the runner's own
  `TestScriptChecks` through the core's `TestScriptInspector` – **all** of them at once, each naming the place, `Test 'read', action 2: …`), *validate*
  ([ADR-0035](0035-validating-testscripts-with-a-local-validator.md)), *profiles* ([ADR-0036](0036-implementation-guides-and-profiles-in-the-workbench.md)).
  Saving refuses (`check-failed`) a TestScript that does not read, does not pass the check or that the validator calls invalid; it writes one that was **not
  validated** and returns that state with it; an undefined profile is shown and does not keep it out. The same code gates what is added, edited and generated.
* **Check needs the draft's own files** (open point): a TestScript of a draft finds its fixtures **among the draft's artifacts first, then in the suite's Example
  Instances** – the inspector takes a list of folders – so a TestScript whose fixture is neither is a problem shown, not a file written.
* **Add is import:** paste, upload (the front end reads the file as text) or point at a file of the workspace (`GET /workspace/files`); the check shows the detected version,
  the suggested name (`TestScript-<id>.json`) and whether it exists; nothing is written until the author saves. **Edit** saves the text as it is; a file keeps its format.
* **Keep as a draft** is a text kept in `<workspace>/.workbench/drafts/<id>/` in the runner's layout, with a `draft.json` for the provenance; the runner does not see it.
  *Save to suite* checks **every** artifact again (with validation), refuses the whole result if one fails or would overwrite a file that `replace` does not name, writes the
  fixtures first and the TestScripts after, and keeps the draft marked as saved. A draft whose `draft.json` cannot be read stays in the list with the reason
  (`DraftSummary.problem`) and can be deleted; it does not keep the others from being used.
* **Generate from an exchange** (the generator `exchange`, deterministic, local): the method and path become the operation – read, vread, search, create, update, patch, delete,
  history, capabilities, transaction/batch and `$operations`; anything else is refused with the list of what is known –, the body of the request a fixture
  `<Type>-<id>.json` (a body from a response drops `meta.versionId`, `lastUpdated` and `source` unless the author says otherwise; a patch document is a `JSONPatch-…` fixture),
  and **the assertions the author chose**: the response suggests the status, the content type, the resource type, the value of each scalar element (as a FHIRPath
  expression, up to 24) and an id kept in a variable. **Only the status is ticked by default, and every suggestion comes with its preview** – what the runner would decide on
  this very exchange, by `AssertionPreview` – so a suggestion that would fail or be an error says so before it is written. It takes one exchange (several are a later step).
* **Answers to the open points:** the shape of `AssertionPreview` (P1); whether check needs the other files of the suite (above); naming (`TestScript-<slug>.json`, fixtures
  `<Type>-<id>`; a taken name gets `-2`, and the fixture's reference follows its file); how a deliberately invalid fixture is marked – an **expectation in the workspace**
  (`fixtures` of `workbench.yml`), not in the resource and not something the runner reads ([ADR-0038](0038-fixture-management-in-the-workbench.md)).
* **Not done:** the editor's structured form (P4), generation from a CapabilityStatement (P4) and from a profile (later), the `validateProfileId` of a *preview*.

## Update 2026-12: P4 – generate from a CapabilityStatement, and the structured editor
* **Generate from a CapabilityStatement** is built (`CapabilityGenerator`, id `capability`): one TestScript for each declared resource type and one for the server, tests for the interactions the statement
  declares, the suite's Example Instances as fixtures, and notes that say what was left out and why. The statement is **pasted, or the response of an exchange** – the workbench does not fetch an address
  on its own account. `CapabilityRunTest` runs the output against the in-memory server.
* **The structured editor** is built as decided above: a second view of the editor, forms drawn from a schema that the server gives per FHIR version (built from the runner's own `ActionVocabulary`, pinned by tests to the
  R4 and R5 readers), and **edits by the path of an element** applied to the text – `set`, `clear`, `add-action`, `remove-action`, `move-action`, `add-test`, `remove-test`, `move-test`, atomically, with
  what the runner ignores kept in place. The result goes through the same check as typed text. **JSON only:** a TestScript in XML is shown as not editable, with the reason.
* **Still not done:** generation from a profile; forms for fixtures, variables, profiles and the metadata of a TestScript; a structured editor of XML.
