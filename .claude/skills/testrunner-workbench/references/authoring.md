# Authoring

TestScripts, fixtures, validators, generation, drafts and the structured editor (ADR-0034 to 0038).

## Adding and editing (P2)

* **One gate for everything that enters a suite** (`TestScriptChecker`): *read* (version reader; `Inspection.readWarnings`) →
  *check* (`core.engine.TestScriptInspector`: the runner's own `TestScriptChecks` + fixture resolution, **all** problems,
  each with its place) → *validate* (`Validators`) → *profile coverage* (`ProfileCoverage`, never blocks). Does not read /
  fails the check / validator says `invalid` ⇒ `check-failed` (422) and **nothing is written**; `not-validated` is written
  and shown. Tests pin suites to **R4** (AUTO detection takes the newest version a TestScript is valid in; an R4 `profile`
  Reference object forces R4, `stopTestOnFail` forces R5).
* **`SuiteFiles` is the only writer**: a name is a plain name (`ArtifactNames`: no folder part, `.json|.xml`, ≤120), atomic
  temp+move (`AtomicFiles`, as for drafts and `workbench.yml`), `NOFOLLOW_LINKS`, an existing file only replaced when the request names it (`replace`), `requireWritable`
  refuses a suite outside the workspace (read-only) *before* any other problem is reported. Never concatenate a name to a
  path anywhere else.
* **Validators** (`Validators`, `ValidatorBackends`): workspace profiles are **attach only** (`validators` section; loopback
  unless `allowRemote`), the managed validator is the implicit `managed` from `workbench.validation.validator-jar`. A request
  is a run's (`ValidationRequest(body, version, profile, suite Profiles dir, IG sources)`, IG source = `name#resolvedVersion`
  or an absolute path; resolved once per 30 s in `Suites.use`). Routing: attached validators of the version, then managed;
  **the adapter's own refusal is the reason shown** (never fewer definitions than the suite has). A profile no suite IG
  defines (and not `http://hl7.org/fhir/`) ⇒ *not validated* without calling the validator. **Negative control**
  (`POST /validators/{id}/check`): valid for a TestScript with `url`/`name`/`status`, invalid without `name`/`status`, else
  *not ready*. Tests: `ValidatorsTest` (stub `StubBackends`), `ValidatorsAttachTest` (real adapter vs `FakeValidatorServer`).
* **Fixtures** (`Fixtures`, `FixtureMark` in section `fixtures` of `workbench.yml`): list = who uses each file (inspector),
  claimed profiles, problems; check = one validation per claimed profile with the suite's IGs, read with the **expectation**
  (`valid`/`invalid` + reason; `invalid` inverts: invalid is as meant, valid is a non-blocking finding); delete of a used
  fixture is a `conflict` unless `force`. A JSON array (JSON Patch) is listed, not validated, no error.
* **Generation** (`Generators`, `Generations`, `Drafts`, `ExchangeGenerator`, `Suggestions`): generators = own +
  `ServiceLoader` adapters; not-local ones are off until `workbench.generators.<id>.enabled=true`. `Generations`: one at a
  time (`generation-active` 409), thread of its own, time limit, limits on artifacts, events with a sequence number (replay;
  SSE at `/generations/{id}/events`), `cancel`; a result that contains the value of a credential is thrown away. A draft is
  **text** in `<workspace>/.workbench/drafts/<id>/` (`Test_Scripts/`, `Example_Instances/`, `draft.json`); *save* re-checks
  every artifact, refuses the whole result on one failure or an unnamed overwrite, writes fixtures first. A draft
  whose `draft.json` cannot be read is in every list with its `problem` and can only be deleted. The generator
  `exchange` takes one exchange, Only the status assertion is ticked by default; every suggestion carries its
  `AssertionPreview` verdict.
* **A new generator or adapter**: implement `Generator`, extend `GeneratorContractTest` (it already caught a generator
  ignoring `maxArtifacts`), declare options (the form is generic). `FakeGenerator` (generator-api test-jar) is the double of
  `GenerationsTest`/`DraftsTest`.
* **Core additions** you may meet: `TestScriptInspector`, `ValidationResult.Issue.line/col`,
  `ExampleInstanceResolver.locate/files`, `ExecutionFactory.builtInNames`.

## Generation from a CapabilityStatement, structured editor (P4)

* **`CapabilityGenerator`** (`generate`, id `capability`, options `resourceTypes`, `writes`): `TargetSpec.text` (+
  `Target.capabilityStatement(text)` in generator-api) is the pasted statement; `Generations.capabilityStatement(spec)` takes
  the text *or the response body of one exchange*, **never a URL** (the workbench fetches nothing for a generation). One
  TestScript for each declared type + one for the server; tests per declared interaction (read, vread, update,
  history-instance, search-type, history-type, create-and-delete); fixtures are the suite's `Type-id.json` Example Instances
  (`example` autocreate/autodelete, `new`); responses are checked with `responseCode` `IN` `200,204`; what is skipped is in
  the notes; the statement's URL is never copied. Held by `CapabilityGeneratorTest` (extends `GeneratorContractTest`, which
  now stubs the Example Instances named in `request.existingNames()`), `CapabilityRunTest` (the output runs green against
  `InMemoryFhirServer`) and `GenerateFromCapabilityIT`. `core.content.FhirElement` is in the core API list of both ArchUnit
  tests for it.
* **Structured editor** (`author.TestScriptStructure`; records `Structure*`, top-level so that `OpenApiContractTest` schema
  names stay unique): `describe(suite, StructureRequest)` returns the parts (setup, test[i], teardown) with their actions as
  fields; `StructureEdit`s are `set|clear|add-action|remove-action|move-action|add-test|remove-test|move-test` **by a
  strictly validated element path** (`setup`, `teardown`, `test[i]`, `…action[j]`), applied together or not at all to the
  JSON text (two-space indent, key order and unknown elements kept; new actions get `warningOnly:false` /
  `encodeRequestUrl:true`; an operation `type` is the Coding of `…/CodeSystem/testscript-operation-codes`). **JSON only**:
  XML ⇒ `editable:false` with the reason. `schema(version)` = `core.engine.ActionVocabulary` (checks → `CheckKind`,
  operations → `OperationKind`, derived from `ActionRules`) + static metadata, **pinned against the R4 and R5 readers by
  `TestScriptStructureTest`** (R5 `assert.response` codes differ; `compareToSourceId` needs exactly one of expression/path,
  or none of the three). Web: `StructureController` (`POST /suites/{suite}/testscripts/structure`,
  `GET /testscript-schemas/{version}`; a controller may not import core types). UI: `ui/structure.ts` (`wb-structure`),
  `lib/structure.ts`, the *Text* / *Operations and assertions* toggle in `ui/testscript-edit.ts` (`.mode-text`,
  `.mode-structure`); a `structure-change` event feeds the text, so the check panel and the save are the text's. Tests:
  `ActionVocabularyTest`, `TestScriptStructureTest`, `AuthoringApiTest`, `structure-page.test.ts`, `structure-lib.test.ts`,
  `StructuredEditIT`.
* **Not done:** XML structured editing, forms for fixtures/variables/metadata, generation from a profile, generation from a
  URL.
