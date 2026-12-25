# testrunner-workbench-web

[Home](../README.md) › [Modules](README.md) › testrunner-workbench-web

The workbench as an **application** ([ADR-0029](../../adr/0029-workbench-modules-and-layering.md)): REST under `/api/v1`, the
security of a local tool, the Spring configuration of the services and the executable jar that also serves the front end. The
controllers call the services and map; they hold no rule.

```sh
java -jar testrunner-workbench-web/target/testrunner-workbench-web-0.1.0-SNAPSHOT-exec.jar --workspace=my-workspace
```

## Start

| | |
|---|---|
| `--workspace=<dir>` | the workspace (`workbench.workspace`, default the working directory); it is created |
| `--server.port` | default `8100`; `0` for a free one |
| `workbench.token` | a fixed token (at least 8 of `A-Za-z0-9._~-`), else a new random one at every start |
| `workbench.allow-remote` | only with a `server.address` that is not loopback **and** a fixed token; the workbench never terminates TLS, a proxy must. The container image sets it, with a random token, and is published on the host's loopback only: [ADR-0040](../../adr/0040-workbench-container-image.md) |
| `workbench.allowed-hosts` | host names besides `127.0.0.1`, `localhost`, `[::1]` that a request may be addressed to |
| `workbench.packages.*`, `workbench.http.*`, `workbench.redact-headers`, `workbench.evaluation.*`, `workbench.validation.*`, `workbench.generation.*`, `workbench.generators.<id>.*` | [configuration](../../configuration.md#workbench) |

At start the log says `The workbench is running. Open http://127.0.0.1:8100/?token=…` – the only place the token is printed.

## The API

`openapi.yaml` (`src/main/resources/workbench/`) is the contract; the front end generates its types from it. A test
(`OpenApiContractTest`) fails if a mapped route is not in it or the reverse, or if a schema does not have the properties of the
record a controller uses (required where the record says `@Nonnull`). Errors are problem details with the type
`urn:testrunner:problem:<kind>` (`validation`, `not-found`, `conflict`, `server-unreachable`, `request-outside-server`,
`path-outside-workspace`, `evaluation-timeout`, `evaluation-busy`, `workspace-invalid`, `check-failed`, `generation-active`, `run-active`, `generator-failed`, `unauthorized`, `forbidden-host`,
`forbidden-origin`, `internal`), a `problems` list for `validation` and the `requestId` of `server-unreachable`. Optional values are
absent, not `null`.

| Controller | Resources |
|---|---|
| `WorkbenchController` | `GET /workbench` – versions with a module, the headers that are secret |
| `ServersController` | `/servers`, `/servers/{id}`, `POST …/check` |
| `IgsController` | `/igs`, `/igs/{id}`, `POST …/check`, `GET …/profiles` |
| `SuitesController` | `/suites`, `/suites/{name}` (with `writable`: below the workspace, so the workbench may write there), `GET`/`PUT …/igs` |
| `ExploreController` | `POST /explore/requests`, `/explore/exchanges/{id}[/raw]`, `POST /explore/evaluations`, `POST /explore/assertion-previews`, `POST …/exchanges/{id}/validate`, `GET …/exchanges/{id}/assertion-suggestions` |
| `ValidatorsController` | `/validators`, `/validators/{id}`, `POST …/check` (the negative control) |
| `TestScriptsController` | `/suites/{suite}/testscripts` (list, add), `POST …/check`, `POST …/validate`, `/suites/{suite}/testscripts/{file}` (read, replace, delete) |
| `StructureController` | `POST /suites/{suite}/testscripts/structure` (the parts of a TestScript after the edits asked for; nothing is written), `GET /testscript-schemas/{version}` |
| `FixturesController` | `/suites/{suite}/fixtures` (list, add), `POST …/check`, `/suites/{suite}/fixtures/{file}` (read, replace, delete), `PUT …/{file}/expectation` |
| `WorkspaceController` | `GET /workspace/files` – what a file of the workspace could be imported as (read only) |
| `GeneratorsController` | `GET /generators` – the generators, their options and whether they are on |
| `GenerationsController` | `POST /generations` (`202`), `GET /generations/{id}`, `POST …/cancel`, `GET …/events` (server-sent events, `Last-Event-ID`) |
| `RunsController` | `POST /runs/preview` (what a run would do), `POST /runs` (`202`, the run, its id is the folder name), `GET /runs`, `GET /runs/{id}`, `POST …/cancel`, `GET …/events` (server-sent events, `Last-Event-ID`, ends with `run-finished`, `run-stopped` or `run-failed`), `GET …/exchanges/{requestId}`, `GET …/report`, `GET …/effective-config`, `GET …/log` |
| `DraftsController` | `/drafts` (`?suite=`), `/drafts/{id}` (`?validate=true`), `PUT /drafts/{id}/artifacts/{artifactId}`, `POST /drafts/{id}/save` |

## Security ([ADR-0031](../../adr/0031-workbench-security.md)) – each rule has a test

`SecurityFilter` runs before everything: `Host` must be a loopback or configured name (DNS rebinding), `Origin`, if there is one, the host and
port of the request or a configured name (other sites, other ports of this machine; no CORS headers are ever sent), the token must be the cookie `workbench-token` (`HttpOnly; SameSite=Strict`, set by
the printed link, which is answered with a redirect that drops the token from the address), compared in constant time. Every
response has `nosniff`, `X-Frame-Options`, `Referrer-Policy` and a CSP; the API is `no-store`. The one exception is the HTML report of a run, which may be shown in a frame of this application (`frame-ancestors 'self'`, `SAMEORIGIN`, a policy that allows no script). `IndexController` serves `index.html`
with a **new nonce per response** in the header (`style-src 'self' 'nonce-…'`) and in `<meta name="csp-nonce">` – scripts have no
nonce, because the front end is a bundle of files. `SecurityStartupCheck` refuses a bind address that is not loopback.

## Tests

`WebTestSupport` starts the application on a random port with a workspace and a package registry of the tests' own; real HTTP, and a
raw socket where `Host` or `Origin` must be anything (`SecurityTest`, 14 tests), `ApiTest` (servers, IGs, suites, explore; a secret
never in a response), `AuthoringApiTest` (real HTTP through add, check, validate, fixtures, generate, draft, save and the events), `RunsApiTest` (preview, start, the events, cancel, 409, the result, an exchange, the report's frame policy, the `testrunner.log` of the application's listener, and the effective configuration **bound by Spring's `Binder` to the configuration the run ran with**), `OpenApiContractTest`, `StartupTest` (loopback, remote with a token), `WorkbenchArchitectureTest` (ArchUnit:
the services use no Spring, servlet or HAPI class and only the core API – and from `validation..` two classes; Spring MVC only here; the generator API knows nothing of the services or Spring; nullness; no package cycles),
`NoParticularIgTest`.

## Build

The executable jar (`-exec`), `THIRD-PARTY-NOTICES.txt` and `licenses/` as in [app](testrunner-app.md), `target/bom.json` (the Java
libraries), the coverage of the workbench's modules (`target/site/jacoco-aggregate/`). The front end comes from
[testrunner-workbench-ui](testrunner-workbench-ui.md) at run time.
