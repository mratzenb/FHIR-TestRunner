# testrunner-workbench-ui

[Home](../README.md) › [Modules](README.md) › testrunner-workbench-ui

The front end of the workbench: an **npm project** inside the Maven build ([ADR-0029](../../adr/0029-workbench-modules-and-layering.md)).
**TypeScript**, **Lit** (web components, no template compiler, no `eval`), **CodeMirror 6** (JSON and XML, read only or editable),
**Vite**, **Vitest** and **ESLint**. No Java. Its jar holds `META-INF/resources/` (the bundle) and `META-INF/bom-npm.json`, which
Spring Boot serves.

## Build

`mvn verify` does everything, with nothing installed beforehand (`frontend-maven-plugin`): Node (`node.version` in the root POM, into
`testrunner-workbench-ui/node/`), `npm ci --ignore-scripts` from the committed `package-lock.json`, `typecheck` (after generating
the API's types from `openapi.yaml` of the web module), `lint`, `vite build` and a **check that the bundle fits the CSP**
(`scripts/check-dist.mjs`: no inline script, handler or `style` attribute, the nonce placeholder in place, no `eval` or `new Function`),
`vitest`, and the SBOM of what the bundle ships (`@cyclonedx/cyclonedx-npm --omit dev`).

| Switch | |
|---|---|
| `-Dfrontend.skip=true` | every front-end step is skipped; the jar has no UI and the web module's `/` says so |
| `-DskipTests` | skips the front end's tests too |
| `-Dnode.download.root=<url>` | where Node comes from (a mirror); `-Dnpm.registry=<url>` a registry for `npm ci` |

* **Behind a company proxy** that intercepts TLS, the JVM may not trust `nodejs.org`: point `node.download.root` at a mirror, or trust
  the proxy's CA in the JVM that runs Maven. Which registry `npm ci` uses is the user's or the CI's npm configuration.
* **The lockfile names `https://registry.npmjs.org/` only** (`scripts/check-lockfile.mjs`, part of `npm run lint`): generated through
  a mirror it would name the mirror. After `npm install` through one, replace its URL prefix with `https://registry.npmjs.org/`
  (npm replaces that host with the configured registry when it installs).
* TypeScript is 5.9 on purpose: `typescript-eslint` and `openapi-typescript` support nothing newer yet.

## Develop

```sh
cd testrunner-workbench-ui
npm ci --ignore-scripts && npm run dev      # http://localhost:5173, proxies /api to the workbench (WORKBENCH_URL, default :8100)
npm run typecheck | lint | test | build
```

Start the workbench and open its printed link once in that browser: the cookie applies to the development port too (cookies are not
bound to a port), and the proxy sets `Host` and `Origin` to the workbench's own, so its checks are as strict in development as in
production – there is no "development origin" setting.

## Source

| Folder | |
|---|---|
| `src/api/` | `schema.d.ts` (generated, not committed), `types.ts` (the names), `client.ts` (`ApiClient`, `ApiError`: a problem keeps what the workbench said), `instance.ts` |
| `src/lib/` | pure logic with tests (P4: `destinations` – the destination rows of a suite's form, `target` – a CapabilityStatement pasted or an exchange id, `structure` – edits and the values of a field): header rows, `LatestOnly` and `debounce` (a slow answer to an earlier expression never replaces the one on screen), formatting, the hash route, the nonce, `describeError`; for authoring `follow` (a generation's events: `EventSource` with a polling fallback, injectable), `validation` (the four states), `names` (the file-name rules of ADR-0031, checked before the request), `save-plan` (what a draft's save would write or replace), `options` (the form of a generator's declared options), `target`, `suggestions`, `validators` |
| `src/ui/` | the views: `wb-app` (page by address: `#/explore`, `#/servers`, `#/igs`, `#/suites`, `#/validators`, `#/runs[/<runId>]`, `#/author/<suite>/<testscripts\|fixtures\|drafts\|generate>/<draft or fixture file>`), `wb-explore`, `wb-exchange`, `wb-evaluation` (live, debounced), `wb-assertion` (live preview), `wb-servers`, `wb-igs`, `wb-suites`, `wb-editor` (CodeMirror; `markers` mark the lines of a validator's or a check's findings), `wb-header-rows`, `wb-problem`; **P2:** `wb-validators` (list, attach, negative control), `wb-validation` (the state and the issues), `wb-check-panel` (the gates in their order), `wb-author` with `wb-testscripts` / `wb-testscript-edit` (*Text* or *Operations and assertions*) / `wb-structure` (P4: the actions of a TestScript as forms drawn from the server's schema; an edit is sent by the path of an element, the text that comes back is the text of the editor) / `wb-import`, `wb-fixtures` / `wb-fixture-edit` / `wb-fixture-check` / `wb-fixture-links`, `wb-drafts` / `wb-draft` / `wb-draft-save`, `wb-generate` with `wb-options-form` (drawn from the generator's declared options – nothing generator-specific) / `wb-generation-run` (progress, cancel) / `wb-suggestions` (each with its preview), and `wb-exchange-validate` in Explore |
| `test/` | Vitest (jsdom) – the logic and each component's states; the whole in a browser is tested by [testrunner-workbench-e2e](testrunner-workbench-e2e.md): the client, the logic, and the views with a fake API (CodeMirror stood in for; `editor.test.ts` tests the real editor's line markers) `labels.test.ts` reads the templates of all views: every field has a name for a screen reader |

The page *Runs* (`wb-runs`, `wb-run-start`, `wb-run-detail`, `lib/runs`): the form (suites, server, run or check, selection globs, limits) with a **preview** of what would run and what keeps it from starting; the live view follows the events by `EventSource` and polls where there is none; Cancel; the result as TestScripts → phases → actions, every request id a button that shows the exchange as text; the report in an `<iframe sandbox>` with no `allow-*`; the effective configuration and the log; the history.

What the page does not do yet is listed in [ADR-0028](../../adr/0028-workbench-vision-and-scope.md#update-2026-12-p3-run-is-implemented) (*Left for later* and *Known limits*): the form starts empty (the last selection is not remembered), the history shows the newest 200 runs, and a run of an earlier start has no live view – its folder is read.

The rules from [ADR-0031](../../adr/0031-workbench-security.md) that the front end keeps: **a body is text** (`textContent` and
CodeMirror documents, never `innerHTML`); styles are constructable stylesheets, plus CodeMirror's `<style>` elements, which get the
nonce from `<meta name="csp-nonce">` (`EditorView.cspNonce`); nothing is loaded from another origin; no inline `style`; a secret is
never kept – a credential is a reference to an environment variable. The one place a value is typed is the run form, for the variables that are not set: a password input, held in memory, sent with that run's request, cleared after it, never put in an address or shown again.
