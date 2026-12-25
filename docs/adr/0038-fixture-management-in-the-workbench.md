# ADR-0038: Fixture management in the workbench – one list, one set of checks, usage and validity visible

**Status: accepted**, implemented 2026-12. Part of the [workbench vision](0028-workbench-vision-and-scope.md). Answers the checklist of
[ADR-0034](0034-authoring-testscripts-add-edit-generate.md#fixture-management-important-to-design-before-p2), which the phase table of
ADR-0028 makes a condition of P2. Uses [ADR-0035](0035-validating-testscripts-with-a-local-validator.md),
[ADR-0036](0036-implementation-guides-and-profiles-in-the-workbench.md) and [ADR-0037](0037-external-generators.md); the runner's own rules are
in the [fixtures page](../wiki/fixtures.md) and [ADR-0012](0012-reference-rewriting.md).

## Context
A TestScript is only as good as the resources it sends and compares. Writing one is mostly choosing, creating, checking and wiring
fixtures, and the runner has more rules around them than around any other element. ADR-0034 decided how a TestScript file is added,
edited and generated; it left the fixtures to a note. Five things make a design necessary:

* a fixture has **two homes** – a file in `Example_Instances/` (one of several spellings of the reference) or a `contained` resource – and
  a **load error** ("no Example Instance found, tried: …") that a run reports only when it starts;
* a fixture is **used by actions** that name it in five elements (`sourceId`, `targetId`, `compareToSourceId`, `minimumId`,
  `variable.sourceId`), so changing or deleting it breaks something the author cannot see in the file;
* its **lifecycle** (`autocreate`, `autodelete`, the order in which fixtures that reference each other reach the server, a cycle that is a
  Setup `error`) is decided by rules of the engine the author should not have to know by heart;
* some of what the runner does is **beyond the specification** (placeholders in fixtures, reference rewriting), and a TestScript that depends
  on it behaves differently on another engine;
* a fixture can be **valid or deliberately invalid** against the profile it claims (the negative example of an IG suite), and the
  validator's verdict means different things in the two cases.

The rule of the vision holds: the workbench reimplements no rule of the runner. What it needs and is not public becomes a small API of
the core ([ADR-0029](0029-workbench-modules-and-layering.md)).

## Decision
* **One list of the fixtures of a suite**, the files directly in its `Example_Instances/` (`*.json`, `*.xml`: what `ExampleInstanceResolver`
  looks at). *Browse, read, create, import, edit and delete* them under the file rules of [ADR-0031](0031-workbench-security.md): below the
  workspace, no link out, **a new file is `<Name>-<rest>.json|xml`** (`Patient-Example01.json`; the resolver's naming, letters, digits,
  `.`, `_`, `-`), an existing file is replaced only by a request that names it. A fixture that is `contained` in a TestScript is shown with
  that TestScript, not in the list: it has no file and no life apart from it.
* **The TestScript's check shows every fixture it declares and where it comes from** – the answer to "what finds it": the reference as
  written, the **file it resolves to** (or `contained`), or the *Load* error before a run, with every file tried. This is the
  core's own resolution, not a copy: a new core API, **`TestScriptInspector`** (`core.engine`), reads a TestScript text with the version
  module, resolves the fixtures in a list of folders with `ExampleInstanceResolver`, applies the checks of `TestScriptChecks` (the
  problems a run reports as *Load*, the unsupported-assertion and the fixture-order warnings) and returns **all** of them. (The
  loader stopped at the first missing file then; both use `FixtureResolver` now, see the last update.) It needs no suite folder, so a text that is being edited and a draft that is not in a suite
  can be checked. The workbench's TestScript check, the fixture list and the draft gates are built on it.
* **Who uses what.** For each fixture the list says which TestScripts use it and in which actions (`Test 'create', action 1: sourceId`),
  taken from the TestScripts of the suite read as the runner reads them. Three views fall out of it: a fixture **nobody uses** (shown, not
  an error), a **reference to a fixture that does not exist** (the load error, in the TestScript's check) and what **deleting** a fixture
  breaks: `DELETE` of a fixture that is used is a `conflict` that names the users, and goes through only with `force=true` – the file is the
  author's, and the TestScripts then show the load error. Renaming is a new file and a delete: the second step shows what breaks.
* **Lifecycle, said once.** For every fixture the check shows `autocreate` and `autodelete` and what they do (created before the setup, deleted
  after the teardown, on each server of a TestScript with several, [ADR-0019](0019-several-servers.md)); the order warning ("fixture 'patient'
  references Organization/org-1, which fixture 'org' creates only later") and the cycle error come from the same `TestScriptChecks` the run
  uses, so they are found while writing, with the runner's words.
* **What the runner does beyond the specification is shown, not hidden.** The inspector lists, for each fixture with a resource, the
  `${placeholders}` it uses and the references to resources that are fixtures of the same TestScript. The workbench adds a **note** to such a
  fixture: the specification sends a fixture as written; this runner replaces placeholders and (with `execution.rewrite-references`)
  rewrites references to what it created; another engine may not. The portable alternatives are named (an id the author chooses through
  `update`; a variable) and the way to test it (`rewrite-references=none`). A note is information, never a block.
* **Validity, with the author's intention.** A fixture is validated against **the profiles it claims** (`meta.profile`, each one) with the IGs
  of the suite, and against the base specification if it claims none ([ADR-0035](0035-validating-testscripts-with-a-local-validator.md): the
  same port, the same request as a run, four states). A fixture meant to be invalid is **marked** – `expectation: invalid` with a reason – and
  the mark decides what the report says: for `valid` (the default) an `invalid` verdict is a finding and blocks saving; for `invalid` the
  verdict `invalid` is *as meant* and a `valid` verdict is the finding ("marked invalid, but the validator accepts it"). **Where the mark lives:**
  not in the resource (that would change what is sent), not in the file name, and not in anything the runner reads – the runner needs none:
  a negative test asserts the server's refusal. It is workspace state, the section `fixtures` of `workbench.yml` (suite, file, expectation,
  reason), so it is reviewed and committed with the rest of the workspace. This answers the open point of ADR-0034. A draft's artifact has the
  same expectation ([ADR-0037](0037-external-generators.md)), and it becomes the mark when the draft is saved.
* **A fixture has a FHIR version.** The workbench converts nothing ([ADR-0033](0033-fhir-version-and-testscript-encoder.md)). The version a
  fixture is validated with is that of the TestScripts that use it, else the suite's pin, else the newest module. A fixture used by TestScripts
  of **different versions** is a finding ("used by R4 and R5 TestScripts: a fixture is one version; make one per version"), and so is a
  fixture of a draft whose version is not the draft's.
* **Where fixtures come from – one list, one set of checks.** By hand (the editor), by import (paste, upload, a file of the workspace), from an
  exchange (the generator of this repository, below), from a generator of another project (an artifact of kind `FIXTURE`,
  [ADR-0037](0037-external-generators.md)), and – later – from an IG's examples. Whatever the source, a fixture reaches the suite through the same
  gate: it parses as JSON or XML, has a `resourceType`, **is validated as above**, and is **written by a visible step** that shows the file name and
  whether it replaces one. *Not validated* is allowed and shown; *invalid* (unless marked) is not written.
* **From an exchange, with a visible decision.** The generator **`exchange`** turns a request into an operation and its body into a fixture. A
  body taken from a *response* carries what the server assigned; the generator **drops `meta.versionId`, `meta.lastUpdated` and `meta.source`** by
  default (option `dropServerAssigned`, on) and keeps `id` (an update needs it); the artifact's notes say what was dropped. A body taken from
  the *request* is kept as it was sent. The option `fixtureSource` chooses `request`, `response` or `none`.
* **The result of a run feeds back** – P3: a fixture the server rejected on `autocreate` (Setup `error`, request id and status) links to the
  fixture and to the exchange. Nothing here prepares it but the request id in the message.

## Alternatives
* *Fixtures only as a by-product of TestScripts* (ADR-0034's first state) – the fixtures nobody uses, the ones that cannot be found and the
  one a delete breaks stay invisible until a run.
* *Copy the resolution and the checks into the workbench* – a second implementation that would drift from the first the day a spelling of a
  reference is added; the inspector is one place.
* *Resolve through `TestRunner.check`* – needs a suite folder and writes a result folder, stops at the first missing fixture, and cannot check a
  text that is not saved.
* *Mark an invalid fixture in the resource* (a tag, an extension) – it would be sent to the server, and the negative test would test the tag.
* *Rewrite or "repair" a fixture that is invalid* – a silent change of what is tested; the author decides.
* *Forbid deleting a used fixture* – the author may be replacing it; the conflict says what breaks and the choice stays theirs.

## Consequences
* The core gets **`TestScriptInspector`** and `Inspection` (additive, in the core API list of both architecture tests) and
  `ValidationResult.Issue` gets an optional `line` and `col` ([ADR-0035](0035-validating-testscripts-with-a-local-validator.md)). The CLI is
  untouched; `TestRunner` keeps its own path.
* The workbench gets the services `Fixtures` and `TestScripts` (`workbench.author`), `Validators` (`workbench.validate`), and the section
  `fixtures` of `workbench.yml`.
* Reading all TestScripts of a suite to find the users costs a read per TestScript; a suite is dozens of files. A listing is computed per request,
  with nothing cached, so that what it says is what is on disk.
* A fixture that has no `resourceType` (a JSON Patch document) is listed with the reason it is not a resource, is not validated, and is not an
  error: the samples of this repository have one.
* Open points: renaming as one step with the references updated (it would rewrite TestScripts, which authoring never does through the model);
  fixtures of a suite that is a package (read-only, not listed for writing); a fixture shipped as an IG example, offered as a source; the link from a
  failed `autocreate` (P3).

## Update 2026-12: implemented (P2)
`Fixtures` and `TestScripts` (`workbench.author`), `TestScriptInspector` (core), the section `fixtures` of `workbench.yml` (`FixtureMark`), the routes under `/suites/{suite}/fixtures`, the page *Author › Fixtures* and
the fixture part of drafts. As decided, with these details:

* **The list** is `Fixtures.list`: every `.json` and `.xml` file directly in `Example_Instances/` (links not followed), with the resource type and id, the claimed profiles (`meta.profile`, JSON and XML, XML read
  without a DTD), the expectation and its reason, **who uses it** (read from the TestScripts of the suite with the inspector – the places are the ones the runner's checks name), `unused`, the FHIR versions of the
  users and the problems of the file (a name that does not start with the resource type – the runner finds fixtures by name –, not JSON or XML, **used by TestScripts of different versions**). A file with no `resourceType`
  (a JSON Patch document is a JSON *array*) is listed with the reason and is not an error; it is not validated.
* **Check and gate.** `POST …/fixtures/check`: parse, then one validation **per claimed profile** (or against the base specification if none) with the suite's IGs; the state is the worst – invalid if any is,
  valid if all are, otherwise *not validated*. Read with the expectation: `valid` and invalid → a **finding** and not savable; `invalid` and invalid → as meant, no finding; `invalid` and valid → a finding ("the
  negative test would not test what it should") that does not block. A reason is required to mark a fixture meant to be invalid. Saving writes the text as it is and sets or removes the mark.
* **Delete** of a used fixture is a `conflict` that names the users and the load error they will get; `force=true` deletes it and its mark. **Replace** only by a request that names the file; the name rule is
  `<Type>-<rest>.json|xml`, an existing odd name can still be edited.
* **Beyond the specification** is a *note* of the TestScript check on each fixture: the placeholders it uses, and the references to resources that are fixtures of the same TestScript, with the portable alternative and
  `rewrite-references=none` – information, never a block. **Order and cycles** come from the same checks a run applies (`TestScriptInspector`).
* **From an exchange**: the generator `exchange` ([ADR-0034 update](0034-authoring-testscripts-add-edit-generate.md)) with `fixtureSource` and `dropServerAssigned`, the notes saying what was dropped.
* **Left:** the link from a failed `autocreate` to the fixture and its exchange (P3); renaming as one step with the references updated; fixtures of a package suite; an IG's examples as a source.

## Update 2026-12: P3 – the result of a run, as far as it feeds back
A failed `autocreate` is not an action of the result but a message of the Setup phase, with the request id in its text. The page *Runs* turned every request id of a phase message into a button, so the
exchange of the request the server rejected – status, `OperationOutcome` – is one click from the message, as text. The link to the *fixture* is still not made: a message names the fixture in prose, and parsing prose
is the wrong way to find it; a structured failure in the engine's result would be the right one and is not part of P3.

## Update 2026-12: one resolution for the run and the check
The run and `TestScriptInspector` each resolved the fixtures of a TestScript, with the same messages written twice, and only the inspector reported every missing one. `core.source.FixtureResolver` is the one
place now. What is missing is no exception but a problem of the loaded TestScript (`LoadedTestScript.problems()`), so a run and `--check` report every missing fixture in one *Load* error, together with what the
other checks find.

## Update 2026-12: from a failed `autocreate` to the fixture
A message of a phase names the fixture it is about (`PhaseMessage.fixture`), so nothing has to be found in a text. The page *Runs* offers to open it: the list of the suite's fixtures says which file is that
fixture of that TestScript **now** (a run knows only its id), and `#/author/<suite>/fixtures/<file>` opens the file. A fixture that is contained in the TestScript has no file, and the page says so.
