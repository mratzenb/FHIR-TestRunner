# ADR-0031: Workbench security – a local tool that sends requests, holds credentials and writes files

**Status: proposed** (2026-12-05, revised 2026-12-07). Part of the [workbench vision](0028-workbench-vision-and-scope.md). The largest cost of the idea.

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
* **`Host` and `Origin` are checked** against the loopback names and the configured ones; anything else is `403`. That defeats
  DNS rebinding and cross-site requests. No CORS headers are sent.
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
  The page has a strict CSP (`default-src 'self'`, no inline script, no `eval`). The HTML report is served with the CSP and
  `X-Content-Type-Options: nosniff` of `HtmlReportWriter`, in a sandboxed frame.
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
  that contains a header of a server.
* Open points: whether the token should also be accepted as a bearer header for scripts; the lifetime of the cookie.
