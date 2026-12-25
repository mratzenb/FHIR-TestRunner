# Front-end build (`testrunner-workbench-ui`)

`frontend-maven-plugin`: install Node (`node.version`, `node.download.root`), `npm ci --ignore-scripts`, `typecheck`, `lint`
(includes `check-lockfile.mjs`: **the lockfile must name `https://registry.npmjs.org/` only** – after an install through a
mirror, `sed` its prefix), `vite build` into `target/classes/META-INF/resources` + `check-dist.mjs` (no inline
script/handler/`style`, nonce placeholder, no `eval`), `vitest`, SBOM (`META-INF/bom-npm.json`). `-Dfrontend.skip=true` skips
all (no UI in the jar); `-DskipTests` skips the front end's tests too. Behind a TLS-intercepting proxy the JVM may not trust
`nodejs.org` (PKIX): set `node.download.root`, or put the Node archive into the plugin's cache
(`~/.m2/…/com/github/eirslett/node/<ver>/node-<ver>-<os>-<arch>.tar.gz`). TypeScript stays 5.x (peer of `typescript-eslint`,
`openapi-typescript`). Lit: `static properties` + class fields with `useDefineForClassFields: false`; do not name a member
`nonce` or `remove` (they clash with `HTMLElement`/`Element`); no inline styles (CSP) – constructable stylesheets, and
CodeMirror gets the nonce.
* **Every field has a name** (`labels.test.ts` fails otherwise): `<label for=…>` with the `id` of the field, a label around it,
  or `aria-label`/`title`; a placeholder is not enough. `wb-editor` takes `label`. Ids are per component (shadow DOM); in a
  list make them from the path or name of the item.
