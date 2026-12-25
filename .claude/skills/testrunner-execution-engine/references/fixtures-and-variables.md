# Fixtures and variables in the code

The rules and their error messages: `docs/wiki/fixtures.md` and `docs/wiki/variables.md`, both with a map of the classes.
Rewriting references is a feature of this runner, not of the specification (ADR-0012).

* **Resolved at each use.** `ExecutionState` keeps fixtures as written; `find`/`require` hand them out through
  `FixtureManager.resolve` (set by `state.resolveFixturesWith`): placeholders by `ResourceContent.replaceText` (values, never
  names), then references to created fixtures (`ExecutionState.serverReference`, keyed by `localReference`).
  `state.fixtureAsWritten` goes around that, for autocreate. After `autocreate`, `find` returns a fixture as it was sent.
* A variable that reads the fixture it is used in is an `error` (cycle guard `resolving`).
* **Rewriting** (`config.ReferenceRewriting`): `AUTOCREATE` sorts by `dependencyOrder` → `creationOrder` (Kahn's algorithm, a cycle
  is a Setup `error`); `NONE` keeps the order and records nothing in `serverReferences`; `ALL` adds
  `FixtureManager.sentByOperation` after a successful create or update (`createsResource`): the id from `Location`, else the
  returned resource, else the URL → `state.serverAssigned`.
* `TestScriptChecks.orderWarnings` finds a fixture sent before one it references; the warning reaches the Setup through
  `TestScriptExecution.setupRecorder`.
* **Variables** are evaluated at each use by `VariableResolver`, on the latest response under that id; an undefined one is a
  `TestScriptException`. Built-in values: `VariableResolver.BUILT_IN` (`testrunner.`), made by
  `ExecutionFactory.builtInValues`, fixed per execution. A new one goes there, into `builtInNames` and into `variables.md`.
* Tests: `FixturesTest`, `PlaceholdersTest`, `ReferenceRewritingTest`, `ResourceContentTest`.
