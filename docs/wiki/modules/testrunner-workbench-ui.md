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
| `src/lib/` | pure logic with tests: header rows, `LatestOnly` and `debounce` (a slow answer to an earlier expression never replaces the one on screen), formatting, the hash route, the nonce, `describeError` |
| `src/ui/` | the views: `wb-app` (page by address: `#/explore`, `#/servers`, `#/igs`, `#/suites`), `wb-explore`, `wb-exchange`, `wb-evaluation` (live, debounced), `wb-assertion` (live preview), `wb-servers`, `wb-igs`, `wb-suites`, `wb-editor` (CodeMirror), `wb-header-rows`, `wb-problem` |
| `test/` | Vitest (jsdom): the client, the logic, and the views with a fake API (CodeMirror stood in for) |

The rules from [ADR-0031](../../adr/0031-workbench-security.md) that the front end keeps: **a body is text** (`textContent` and
CodeMirror documents, never `innerHTML`); styles are constructable stylesheets, plus CodeMirror's `<style>` elements, which get the
nonce from `<meta name="csp-nonce">` (`EditorView.cspNonce`); nothing is loaded from another origin; no inline `style`; a secret is
never asked for – a credential is a reference to an environment variable.
