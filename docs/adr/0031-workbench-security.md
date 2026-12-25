# ADR-0031: Workbench security – a local tool that sends requests, holds credentials and writes files

**Status: accepted**, implemented 2026-12 (written 2026-12-05, revised 2026-12-07). Part of the [workbench vision](0028-workbench-vision-and-scope.md). The largest cost of the idea.

## Context
The workbench is meant for one person on one machine, but it is a web server. It
* sends arbitrary HTTP requests from the host, with credentials: a path to **server-side request forgery** (internal
  addresses, cloud metadata) if the target is free text;
* holds secrets – tokens, client secrets, `Authorization` headers;
* writes files – TestScripts, Example Instances, run folders – a path to **path traversal**;
* starts a process (`validator_cli.jar`) and evaluates user-supplied expressions – FHIRPath and regular expressions can run
  very long;
* **downloads packages** when an IG is added at test time ([ADR-0036](0036-implementation-guides-and-profiles-in-the-workbench.md)),
  and unpacks and reads them: another outbound path, and archives whose content nobody here wrote;
* **runs code of another project** – a generator ([ADR-0037](0037-external-generators.md)) in the JVM, as a process or as a service –
  and takes its output, which is text that ends up in files;
* shows **untrusted content**: the body of a response is whatever the server sends, and a FHIR resource carries XHTML
  (`text.div`) that a browser would render and run;
* listens on a port that **any web page in the user's browser can try to reach** (CSRF, DNS rebinding) and that **other users
  of the machine** can reach.

The runner already has the building blocks: header redaction in the communication log
(`ReportingConfig.DEFAULT_REDACT_HEADERS`), a report writer that escapes all text and sets a CSP
([ADR-0007](0007-logging.md)), the rule that a TestScript never decides where requests go ([ADR-0019](0019-several-servers.md)).

## Decision
* **Loopback only.** The server binds `127.0.0.1` (and `::1`). Another address is refused at start unless
  `workbench.allow-remote=true` *and* an access token is set; the workbench never terminates TLS itself, so remote use means a
  proxy that does.
* **An access token per start.** The workbench generates a random token, prints it as a link
  (`http://127.0.0.1:<port>/?token=…`), and the browser keeps it in an `HttpOnly; SameSite=Strict` cookie. Every API call needs
  it. It protects against other users of the machine and against pages that guess the port. `workbench.token` fixes it for a
  container or a script.
* **`Host` and `Origin` are checked**; anything else is `403`. `Host` is a loopback name or a configured one, which defeats DNS
  rebinding. `Origin` is the host *and port* the request is addressed to, or a configured host (a proxy in front may set a `Host`
  of its own), which defeats cross-site requests – also from a page another program serves on a port of this machine, to which
  the browser sends the cookie too. No CORS headers are sent.
* **Requests go only to configured servers.** The explore API takes a server id and a path relative to its base, never a URL.
  A link a response contains (paging) may be followed only if it starts with the base of that server. Servers are added by the
  user in the UI, scheme `http` or `https`; nothing is discovered. Redirects are **not followed** in the explorer
  (`HttpConfig.followRedirects=false`): a `3xx` is shown as it is, and following it is the user's step.
* **Credentials are references** ([ADR-0032](0032-workspace-and-server-configuration.md)). Nothing secret is written to the
  workspace; the API never returns a secret (write-only fields); the headers named in `reporting.redact-headers` are masked in
  every exchange the API returns, as in the communication files.
* **Files only below the workspace** – and the package cache. Every path is normalized and must stay below the workspace root,
  symbolic links included; TestScript names are `TestScript-*.json|xml`, Example Instances `<Type>-<id>.json|xml`; an existing file
  is replaced only on an explicit request that names it. The one other place the workbench writes is the **package cache**
  (`packages.cache-dir`, default `~/.fhir/packages`), only by resolving a package as a run does, with the check that no archive
  entry leaves the package folder that `PackageSuites` has already. An **IG folder or file outside the workspace** is read, never
  written, and only because the user entered its path in the IG entry; it is read as StructureDefinitions and the other conformance
  resources, and nothing of it is served as a file – the API returns what was parsed.
* **IGs come from configured places only.** A package is resolved by id and version from `packages.registry` and
  `packages.ci-build`, the places a run uses; no URL is accepted as an IG source in v1. A package is **untrusted content**: shown
  as text, with a limit on the size of what is indexed and listed, and a checksum that is verified where the registry gives one
  and **said to be absent** where it does not ([ADR-0018](0018-package-resolution.md)).
* **Generators are chosen at build time and get nothing secret.** An adapter is on the class path because the application was built
  with it; no jar is loaded from the UI or a folder. A process is started only from the configured path with arguments built from
  configuration, a service is called only at its configured URL (loopback by default), as for the validator
  ([ADR-0035](0035-validating-testscripts-with-a-local-validator.md)). A generator is given the IG locations, a target, options and
  exchanges the author picked (redacted like every exchange the API returns) – **never a credential, a header of a server or a server URL**. What it returns is **untrusted
  text**: limited in number and size, shown as text, and its proposed file names checked by the rules above before they are shown
  as files to be written, never used as a path. One that works off the machine is off until it is turned on
  ([ADR-0034](0034-authoring-testscripts-add-edit-generate.md)).
* **Untrusted content is text.** The front end puts bodies into the page as text, never as HTML, and shows XHTML as source.
  The page has a strict CSP: `default-src 'self'`, `script-src 'self'` – the front end is a bundle of files with hashed names, so
  no inline script, no import map and no `eval` – and `style-src 'self'` with a **per-response nonce**. The nonce is for CodeMirror,
  which inserts `<style>` elements (`EditorView.cspNonce`); Lit uses constructable stylesheets and needs none. `index.html` is
  therefore the one resource the web module does not serve as a static file: a small handler puts the nonce into the header and
  into a `<meta>` the front end reads. If that proves impractical the fallback is `'unsafe-inline'` for `style-src` alone, never
  for scripts, as a decision of its own. The HTML report is served with the CSP and `X-Content-Type-Options: nosniff` of
  `HtmlReportWriter`, in a sandboxed frame.
* **The front end is code from the network, and says so.** It is built from a committed lockfile with `npm ci --ignore-scripts`;
  its production dependencies are few and named in [ADR-0029](0029-workbench-modules-and-layering.md); nothing is loaded at run
  time from another origin (no CDN, which the CSP would refuse); Dependabot and the SBOM (`bom-npm.json`) cover its tree. The
  development server (`vite`) proxies `/api` to the workbench and sets `Host` and `Origin` to the workbench's, so the checks
  above stay as strict in development as in production and there is **no "development origin" setting** on the server; the cookie
  of the printed link applies to the development port too, as cookies are not bound to a port.
* **Processes and expressions are bounded.** The validator is started only from the configured jar with arguments built from
  configuration, never from request input. An evaluation has a time limit and a result limit
  ([ADR-0030](0030-workbench-api-and-live-events.md)); the pool that runs them is bounded.
* **A log of what was sent.** Every request goes through the communication log like a run's; nothing is sent that is not on
  disk afterwards. A generation keeps its request (and, for a service, the exchange) with the draft, and a package that was
  downloaded is in the cache, listed with its origin.

## Alternatives
* *No authentication on localhost* – a browser tab on another site can reach `127.0.0.1`, and a shared machine has other users.
* *Users and roles* – the tool is for one person; a hosted, multi-user service is a non-goal of the vision.
* *Free URLs in the explorer* – the most flexible and the SSRF.
* *A desktop shell instead of a browser* – avoids the port, adds packaging ([ADR-0028](0028-workbench-vision-and-scope.md)).

## Consequences
* The first start needs the printed link; a bookmark without the token does not work after a restart unless `workbench.token`
  is set.
* Running the workbench in a container for others, or behind a proxy, is possible but a deliberate act with a token and TLS
  in front.
* Each rule has a test: the filter with wrong `Host`, `Origin` and token; a path with `..` and a symbolic link; a request to a
  server that is not configured; a redirect; a body that contains `<script>`; a secret in an API response; an IG with a URL as its
  source; an archive with an entry outside the package; a generator result whose file name is `../x.json`, that is too large, or
  that contains a header of a server; the served `index.html` with a nonce that differs on every response, and a built front end
  with no inline script.
* Open points: whether the token should also be accepted as a bearer header for scripts; the lifetime of the cookie.

## Update 2026-12: P1 – what is implemented, and tested
Loopback and the start check (`SecurityStartupCheck`, `StartupTest`: another address is refused unless `workbench.allow-remote=true`
with a fixed token); the access token (`AccessToken`, 256 bits, constant-time compare; a configured one needs 8 characters of
`A-Za-z0-9._~-`, because it is a cookie value) and the printed link (a `GET` with `?token=` sets the cookie, `HttpOnly;
SameSite=Strict` – `Secure` where the request is – and redirects without the token; only a `GET` is honoured); `Host` and `Origin`
(`SecurityFilter`, `SecurityFilterTest`, with raw sockets in `SecurityTest`: other hosts, another port, `Origin: null`, a preflight; no CORS header is ever sent); the
headers and the CSP of every response; `index.html` by `IndexController` with a nonce per response (`SecurityTest`: it differs, it is in
the header and the `<meta>`, no `unsafe-inline`); requests only to configured servers by a path below the base, no redirect followed,
a link below the base accepted, `..`, another host, `//host`, a backslash or a space refused before anything is sent (`ExplorerTest`);
credentials as references, a plain credential refused without repeating it, nothing secret in the workspace file, the log or any
response, headers masked in what the API returns (`ExplorerTest`, `ApiTest`); `Workspace.resolveInside` (`..`, an absolute path and a
link out of the workspace – `WorkspaceTest`), which the entries of IGs and suites use for the relative paths they store; no URL as an IG
source; evaluation bounded (`BoundedEvaluatorTest`). The front end shows bodies as text only, and `check-dist.mjs` fails the build if
the bundle needs an inline script, an inline `style` or `eval`.

* **Later phases:** writing TestScripts and fixtures (the rest of "files only below the workspace"), generators, the run and its
  report frame. The package archive guard is the core's (`PackageResolver`), unchanged.
* **Open points as decided for now:** a bearer header for scripts is not accepted; the cookie is a session cookie.

## Update 2026-12: P2 – what is implemented, and tested
Writing files is now part of the workbench, so the rules of "files only below the workspace" have code (`SuiteFiles`, `Workspace.resolveInside`) and tests
(`TestScriptsTest`, `FixturesTest`, `DraftsTest`, `AuthoringApiTest`):

* **A name is never a path.** A file the workbench writes or reads for a suite is a plain name: no folder part, letters, digits, `.`, `_`, `-`, ending in
  `.json` or `.xml` (`ArtifactNames`, a new TestScript `TestScript-<name>.json|xml`, a new fixture `<Type>-<id>.json|xml`, at most 120 characters); `..`,
  `/`, `\`, a NUL, a space are refused with a `validation` problem and nothing is touched. A name a generator proposes goes through the same check
  **before** it is shown; one that fails is replaced by a safe name and the draft says so.
* **Only below the workspace, no link followed.** A suite outside the workspace is read and never written – refused with `path-outside-workspace` **before** the
  author is asked to fix any problem of the text –; only regular files are listed or read (`NOFOLLOW_LINKS`), a file that is a link is not written through; a write is
  a temporary file that replaces the target atomically; an existing file is replaced only by a request that names it (`replace`, or the name in `replace` of
  a draft's save).
* **Import is reading** (`GET /workspace/files`): a path below the workspace, `.json` and `.xml` only, size-limited, nothing written.
* **Untrusted content is parsed safely.** A fixture in XML is read without a DTD and without external entities (a `DOCTYPE` is a problem of the file); a text
  is limited to 5,000,000 characters.
* **A generator is given no credential and no URL of a server** – an exchange arrives as data with the path relative to the base, the headers that describe
  content, response headers with every secret masked – and **what it returns is untrusted**: a result with more or larger artifacts than the limits is
  thrown away, so is one that contains the **value of a credential** the workbench holds (the environment variables the server profiles refer to; the
  value is never repeated in the message). A generator that does not work on this machine only is **off until it is turned on**
  (`workbench.generators.<id>.enabled=true`). Generators are on the class path because the application was built with them.
* **A validator that is attached is a place the content is sent to:** loopback only, another machine needs `allowRemote` on the profile, visibly.
* **Later phases:** runs, and the report frame.

## Update 2026-12: P3 – runs, and the report in its frame
* **A run id is a folder name and nothing else** (`RunFolders`): it is checked against `(run|check)_<yyyy-MM-dd_HH-mm-ss-SSS>` before it is joined to a path, a folder that is a link is not followed, and an exchange is found by
  a request id of the form `REQ-<digits>` that `RunExchanges` has listed – never by a path the request names. Tests: `RunsTest.aRunIdIsOnlyTheNameOfAFolderOfTheRunsAndALinkIsNotFollowed`, `RunsApiTest.whatIsWrongIsAProblemDetailWithItsOwnType`.
* **Credentials of a run.** The profiles hold references; the run resolves them from the environment, and a value *typed for this run* (`StartRun.secrets`) wins over the environment and lives in that run's configuration
  only. The effective configuration is rendered from a configuration built with every variable left as its reference, so no value can reach it; the communication log masks the headers of `redact-headers`; a test
  writes a run with a secret and reads every file below the workspace for it (`RunsTest.aMissingEnvironmentVariableIsSaidBeforeAnythingStartsAndCanBeGivenForOneRun`), another reads the responses of the API
  (`RunsApiTest.theConfigurationARunRanWithIsOneTheCommandLineBindsToTheSame`). `StartRun.toString()` names the secrets, never their values.
* **The HTML report is the one response that may be framed – by this origin.** `SecurityFilter` answers `GET /api/v1/runs/{id}/report` with `default-src 'none'; style-src 'unsafe-inline'; frame-ancestors 'self'; base-uri 'none'`
  and `X-Frame-Options: SAMEORIGIN`; every other response keeps `frame-ancestors 'none'` and `DENY`. The page has no script and its own `<meta>` policy allows none; the front end shows it in an `<iframe sandbox="">` – no
  `allow-scripts`, no `allow-same-origin` – and offers the same address in a new tab. The links of the report into `communication/` lead nowhere in the workbench: the exchange of a request id is read through the API
  and shown as text. `RunsApiTest.theReportIsAPageWithoutScriptThatOnlyThisApplicationMayFrame` pins the headers (one policy, not two).
* **What a run may do** is what the command line may: it sends requests to the servers of the workspace's profiles, writes below `<workspace>/runs`, and uses the validators of the workbench ([ADR-0035](0035-validating-testscripts-with-a-local-validator.md)).
  A suite outside the workspace is read and run, never written.
* **Later phases:** none for runs.

## Update 2026-12-24: a container is the one legitimate `allow-remote` ([ADR-0040](0040-workbench-container-image.md), implemented)
A server in a container has to listen on `0.0.0.0`, so the start check fires there. The image's launcher (`testrunner-workbench-web/docker/workbench`) satisfies it – `workbench.allow-remote=true` and a **random** token of 48 hex characters per start, printed
in the link in the log – instead of changing it, and the port is published on the host's loopback only (`127.0.0.1:8100:8100`: a rule of the documentation, the image cannot see how its port is published). There is no fixed default token.
`SecurityStartupCheck` and `SecurityFilter` are unchanged. Tested on the built images (`ci/smoke-test-workbench-image.sh`): without the cookie 401, with it 200 and a CSP with a nonce, a foreign `Host` or `Origin` 403, and the token the launcher made
is the only one that works. Reaching the container by another name needs `WORKBENCH_ALLOWED_HOSTS`; remote use behind a TLS proxy is allowed by the settings and neither tested nor supported.
