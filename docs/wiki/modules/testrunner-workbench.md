# testrunner-workbench

[Home](../README.md) › [Modules](README.md) › testrunner-workbench

The **services** of the workbench ([ADR-0028](../../adr/0028-workbench-vision-and-scope.md), phase P1): one class per job,
constructor injection, immutable records for results, **no Spring and no HTTP server** – a front end calls them, and so could a
CLI or an IDE plugin. It depends on `testrunner-core` and on Jackson (JSON and YAML); the FHIR versions are found at run time.

## Packages and what is in them

| Package | Holds |
|---|---|
| `workbench` | `Workbench` (the services, wired on one workspace; owns what must be closed), `WorkbenchConfig` |
| `workbench.common` | `WorkbenchException` (a *kind* per problem type of the API), `Identifiers`, `References` (`${NAME}` references to environment variables) |
| `workbench.workspace` | `Workspace` (the folder; **files only below it**, links included), `WorkbenchStore` (the one file the workbench owns, `.workbench/workbench.yml`: read afresh, written atomically, unknown sections kept), the persisted records `ServerProfile`, `OAuth2Profile`, `LastCheck`, `IgEntry`, `IgSource`, `Suite` |
| `workbench.server` | `ServerProfiles` (create, change, delete, **Check**), `ServerConnection` (sends through `FhirHttpClient` and the communication log, to configured servers only), `ServerCheck` |
| `workbench.ig` | `IgEntries` (entries; *Check* resolves as a run does by `core.ig`; profiles; `inspect` for a suite), `IgCheck`, `IgProfileView`, `IgView` |
| `workbench.suite` | `Suites` (a suite's folder, FHIR version, server and **bound IGs**), `SuiteView`, `SuiteIgs` |
| `workbench.explore` | `Explorer` (send, exchange, raw, evaluate, preview), `BoundedEvaluator` (time limit, bounded pool), `EvaluationNotes` (`workbench/evaluation-notes.json`) and the request and result records |

The package dependencies run one way (`workspace` ← `ig`, `suite`, `server` ← `explore`), checked for cycles by the architecture test of
the web module.

## What it guarantees

* **One engine.** A request goes through `FhirHttpClient`, an expression is evaluated by `ExpressionEvaluator`, an assertion is read
  by the version's `readTestScript` and decided by `AssertionPreview`, an IG is resolved by `ImplementationGuides`. Nothing is a copy.
* **Requests only to configured servers** ([ADR-0031](../../adr/0031-workbench-security.md)): a server id and a path below its base –
  a URL is accepted only if it is below that base, `..` and another host are `request-outside-server`, a redirect is shown, never
  followed.
* **Credentials are references.** A header named in `redactHeaders` (default `Authorization`, `Proxy-Authorization`, `Cookie`,
  `Set-Cookie`) and the OAuth2 client secret may only be written as `${NAME}` (with an optional scheme: `Bearer ${TOKEN}`); a
  plain value is refused and never repeated in the message. The reference is resolved when a request is sent; a variable that is not
  set names itself and nothing is sent. What is returned masks these headers (`Bearer ***`, `HttpHeaders.redacted`).
* **Everything sent is on disk:** `<workspace>/.workbench/explore/session_<time>/communication/explore/REQ-0001_GET_Patient_1/…`,
  the runner's layout, read back by `RunExchanges`. Request ids are unique within a session; the last 200 exchanges are in memory.
* **Evaluation is bounded** (`EvaluationLimits`): 5 s, 4 at once (one more is `evaluation-busy`), 1000 values, 1 MB of values.
* **Nothing names an IG.** `NoParticularIgTest` scans what the module ships for AT Core; the tests run with two IGs of their own
  (`example.ig`, `other.ig`) from a `FakePackageServer`.

## Tests

`WorkbenchFixture` (a workspace, a package registry and two small IGs of the tests' own, an environment map) and then one test class
per service: `WorkspaceTest`, `WorkbenchStoreTest`, `IgEntriesTest`, `SuitesTest`, `ServerProfilesTest` (with `InMemoryFhirServer`),
`ExplorerTest` (the rules of where a request may go, credentials never shown or written, evaluation, previews on R4 and R5),
`BoundedEvaluatorTest`, `IdentifiersAndReferencesTest`, `NoParticularIgTest`, `WorkbenchTest`.

See also: [testrunner-workbench-web](testrunner-workbench-web.md), [testrunner-workbench-ui](testrunner-workbench-ui.md).
