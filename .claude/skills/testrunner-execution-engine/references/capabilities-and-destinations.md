# Required capabilities and destinations in the code

The rules: `docs/architecture.md` › Required capabilities and destinations, `docs/configuration.md` › TestScripts for several
servers, ADR-0019.

## Capabilities (`CapabilityCheck`, one per run)

* `metadata.capability` → `model.CapabilityRequirement`; only `required = true` is checked. The required statement is loaded with
  the TestScript into `LoadedTestScript.capabilities()` (`ExampleInstanceResolver.find`; a `|version` is ignored).
* The statement of the server is asked once per base URL and run (`ConcurrentHashMap`), with the client of the first TestScript
  that needs it.
* The comparison: `content.FhirElement` (JSON and XML in one shape, `_x` extensions merged, decimals exact) →
  `only(CapabilityCheck.COMPARED)` → `notContainedIn(server, path, CapabilityCheck.AT_LEAST)`. `minimumId` uses the same with
  `FhirElement.EQUAL`: repeated values are matched one to one (bipartite matching).

## Destinations

* `TestScript.destinationIndexes()` (model) is the one source of the indexes a TestScript names; `Destinations.indexes`
  delegates, `TestRunner.Listed.destinations()` exposes it.
* `Destinations.map` finds the servers, in `TestScriptRunner.execute`, so in a run only: `--check` needs no server.
  `TestScriptChecks.destinationProblems` has the rules of the TestScript itself, also in check mode.
* `ExecutionFactory` builds one `FhirHttpClient` per index (`Servers.Endpoint`), all writing to one communication folder.
  `TestScriptExecution` routes with `servers.of(operation)` and calls `state.onServer(n)` first.
* `ExecutionState` keeps created fixtures and server references **per server** (`Created(server, fixture)`); `find` answers for the
  current one. `FixtureManager.autocreate`/`autodelete` and `checkCapabilities` go over every server.
* Tests: `CapabilitiesTest`, `SeveralServersTest`, `HapiServerIT`.
