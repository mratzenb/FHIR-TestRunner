# Authoring in the code

TestScripts, fixtures, validators, generation, drafts and the structured editor. What was decided, and how it behaves, is in
ADR-0034 (TestScripts, drafts), 0035 (validators), 0037 (generators) and 0038 (fixtures), each with its updates; the classes are
listed in `docs/wiki/modules/testrunner-workbench.md`.

## Adding and editing

* **One gate** (`TestScriptChecker`), for everything that enters a suite: read → check (`TestScriptInspector`) → validate
  (`Validators`) → `ProfileCoverage`, which never blocks. A new way in goes through it.
* **`SuiteFiles` is the only writer**: plain names (`ArtifactNames`), atomic (`AtomicFiles`, as for drafts and `workbench.yml`),
  `NOFOLLOW_LINKS`, an existing file only if the request names it. `requireWritable` refuses a suite outside the workspace
  *before* any other problem is reported.
* **Tests pin a suite to R4**: AUTO takes the newest version a TestScript is valid in. An R4 `profile` (a Reference object) forces
  R4, `stopTestOnFail` forces R5.
* **Validators** (`Validators`, `ValidatorBackends`): attached ones are in the section `validators` of `workbench.yml`, the managed one
  is the implicit `managed` from `workbench.validation.validator-jar`. Copy no rule of an adapter into the routing: its own
  refusal is the reason shown. A profile that no IG of the suite defines is *not validated* without asking the validator.
  Resolved IGs are kept for 30 s in `Suites.use`. Tests: `ValidatorsTest` (stub `StubBackends`), `ValidatorsAttachTest` (the real
  adapter against `FakeValidatorServer`).
* **Fixtures** (`Fixtures`; `FixtureMark` in the section `fixtures`): a fixture that is meant to be invalid inverts the result of its
  check. A JSON array (JSON Patch) is listed and not validated.

## Generation and drafts

* **`Generators`**: the workbench's own and the adapters found by `ServiceLoader`; one that is not local is off until
  `workbench.generators.<id>.enabled=true`. **`Generations`**: one at a time, on a thread of its own, with events (`EventStream`), a time
  limit and limits on the artifacts. A result with the value of a credential is thrown away.
* **`Drafts`**: text in `<workspace>/.workbench/drafts/<id>/`. *Save* checks every artifact again and writes all or nothing, fixtures
  first. A draft whose `draft.json` cannot be read is in every list with its `problem` and can only be deleted.
* **A new generator or adapter**: implement `Generator`, extend `GeneratorContractTest` (it already found a generator that ignored
  `maxArtifacts`), declare the options; the form is drawn from them. `FakeGenerator` (test-jar of the generator API) is the double
  in `GenerationsTest` and `DraftsTest`.
* **`ExchangeGenerator`** takes one exchange. `Suggestions` gives each assertion the verdict of `AssertionPreview`; only the status is
  ticked by default.
* **`CapabilityGenerator`** is given the statement as text or as the response of an exchange, **never a URL**: the workbench
  fetches nothing for a generation. `CapabilityRunTest` runs what it generates against `InMemoryFhirServer`;
  `GenerateFromCapabilityIT` does it in the browser.

## Structured editor (`TestScriptStructure`)

* `describe(suite, StructureRequest)` applies `StructureEdit`s – **by a strictly validated element path** (`setup`, `teardown`,
  `test[i]`, `…action[j]`), all or none – to the JSON text and returns the parts as fields. Key order and unknown elements stay.
  JSON only: XML is `editable:false` with the reason.
* `schema(version)` is made from `core.engine.ActionVocabulary`, which is derived from `ActionRules`, and is **pinned against the R4 and
  R5 readers by `TestScriptStructureTest`**: the codes of `assert.response` differ, and `compareToSourceId` needs exactly one of
  expression and path, or none of the three.
* The records `Structure*` are top-level, so that the schema names of `OpenApiContractTest` stay unique. A controller may not
  import core types.
* Front end: `ui/structure.ts` (`wb-structure`), `lib/structure.ts`, the toggle in `ui/testscript-edit.ts` (`.mode-text`,
  `.mode-structure`). The event `structure-change` feeds the text, so the check panel and the save work on the text.
* Tests: `ActionVocabularyTest`, `TestScriptStructureTest`, `AuthoringApiTest`, `structure-page.test.ts`, `structure-lib.test.ts`,
  `StructuredEditIT`.
