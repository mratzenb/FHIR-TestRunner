# Required capabilities (`CapabilityCheck`) and destinations

* `metadata.capability` → `model.CapabilityRequirement`. Only `required = true` is checked. The CapabilityStatement
  named by `capabilities` is loaded with the TestScript from Example Instances (`ExampleInstanceResolver.find`, like a
  fixture: `CapabilityStatement-<id>.json|xml`; a `|version` is ignored) into `LoadedTestScript.capabilities()`.
* The server's statement: `GET [base]/metadata`, once per base URL per run (one `CapabilityCheck` per run, cache is
  a `ConcurrentHashMap`), sent with the client of the first TestScript needing it.
* Comparison: `content.FhirElement` (JSON and XML in one shape, `_x` primitive extensions merged, decimals exact
  via `content.Json`) → `only(CapabilityCheck.COMPARED)` (RESTful interface: fhirVersion, formats, resource types,
  interactions, search params, operations, conditional/versioning flags) → `notContainedIn(server, path,
  CapabilityCheck.AT_LEAST)`: the `minimumId` rules (order free, extra allowed, duplicates need own counterpart;
  bipartite matching), but a value is met by more support (ordered codes, flags, `full-support`, format mime types).
  `minimumId` itself uses `FhirElement.EQUAL`. Every difference is a message.
* The required CapabilityStatement is looked up in Example Instances, then next to the TestScripts (package root).
* Destinations (ADR-0019): `TestScript.destination` → `model.Destination`; `operation.destination` →
  `Operation.destination()`; `metadata.capability.destination` → `CapabilityRequirement.destination()`. The runner plays
  every origin. `TestScript.destinationIndexes()` (model; `Destinations.indexes` delegates,
  `TestRunner.Listed.destinations()` exposes it; `run --list` prints "addresses N servers") = every index named; **one** (or
  none) ⇒ one server: `suite.fhirServers().get(index)` else `fhirServerOf(suite)` (one undeclared `destination: 1` is fine).
  **Several** ⇒ `Destinations.map` needs each index in `suites[n].fhir-servers` (no fallback to `fhir-server`), else a Load
  `error` naming `testrunner.suites[i].fhir-servers.<n>.base-url` (in `TestScriptRunner.execute`, run only – `--check` needs no
  server). `TestScriptChecks.destinationProblems` (also in check mode): index declared twice; with several servers an
  operation without `destination`, or naming / a capability naming an index not declared (if any are declared).
* Execution with several servers: `ExecutionFactory` builds one `FhirHttpClient` per index (`Servers.Endpoint`: index,
  base, client with that server's headers/OAuth2; one communication folder per TestScript). `TestScriptExecution`
  routes each operation (`servers.of(op)`, logged "to destination n") and calls `state.onServer(n)` first;
  `RequestFactory.create(op, base)`. `ExecutionState` keeps created fixtures and server references **per server**
  (`Created(server, fixture)`); `find` returns a fixture as created on the current server. `FixtureManager.autocreate`
  creates on every server (each in dependency order), `autodelete` deletes each copy from its server.
  `checkCapabilities` checks per server: a requirement with `destination` only there, without on every server; unmet ⇒
  "The server of destination n …". `TestScriptResult.fhirServers` = bases in index order.
