# Front end, browser tests, server lab, Docker

The parts of the build that need more than Java and Maven. Commands of everyday work are in the skill.

## Front end

The workbench's front end (`testrunner-workbench-ui`) is part of `mvn verify`: `frontend-maven-plugin` downloads the Node of
`node.version` into the module, runs `npm ci --ignore-scripts`, typecheck, lint, `vite build`, the CSP check, Vitest and the
npm SBOM (≈15 s once Node is there). It needs the network for Node (`node.download.root`) and the npm registry (the user's
`.npmrc`; `npm.registry` overrides). `-Dfrontend.skip=true` skips all of it (no Node, no UI in the jar – the web module's
tests do not need it); `-DskipTests` skips its tests. The module alone: `mvn -B -pl testrunner-workbench-ui verify`. Run the
workbench: `java -jar testrunner-workbench-web/target/testrunner-workbench-web-0.1.0-SNAPSHOT-exec.jar --workspace=<dir>` and
open the printed link; always smoke-test this jar after changing dependencies (a test-scoped declaration in its POM once
dropped a library from the jar while every test passed). `testrunner-workbench` (services) is tested by
`mvn -B -pl testrunner-workbench -am test`; the generator contract (and its kit) by
`-pl testrunner-workbench-generator-api -am test`; the web module by `-pl testrunner-workbench-web -am` (add
`-Dfrontend.skip=true` to leave the UI out). The compiler is `-Werror` with `-Xlint:all` (Jackson's `JsonNode.fields()` is
deprecated – use `properties()`).

| Symptom | Cause |
|---|---|
| `Could not download Node.js … PKIX path building failed` | a proxy that intercepts TLS and a JVM that does not trust it: give `-Dnode.download.root=<mirror>`, trust the CA in the JVM, or put `node-<version>-<os>-<arch>.tar.gz` into `~/.m2/…/com/github/eirslett/node/<version>/` of the local repository (it is used instead of a download) |
| `npm error code E401` / `Incorrect or missing password` | the npm registry of `~/.npmrc` wants a login (an expired token): `npm login` for that registry |
| `package-lock.json names a registry other than https://registry.npmjs.org/` (lint of the UI module) | the lockfile was written through a mirror: `sed -i '' 's#<mirror prefix>#https://registry.npmjs.org/#g' package-lock.json` in `testrunner-workbench-ui`, then `npm ci` again |

## Browser tests

The module `testrunner-workbench-e2e` (ADR-0039) is in **every** build (compiled, in the IDE project; Playwright's 230 MB
driver bundle is downloaded once – `-pl '!testrunner-workbench-e2e'` leaves it out) but its tests **run only on request** –
`-Pe2e` (a root profile: sets the property `workbench.e2e=true`, which the module's failsafe passes on; `-Pfull` sets it
too), `-Dworkbench.e2e=true` or env `WORKBENCH_E2E=true` (what the IDEA run configurations set); else every test is skipped
with the reason. Run only them:
`mvn -B -pl testrunner-workbench-e2e -am verify -Pe2e -Dworkbench.e2e.browser=chrome -Dtest=NoSuchTest -Dsurefire.failIfNoSpecifiedTests=false -Dit.test='at.hl7.testing.runner.workbench.e2e.*IT' -Dfailsafe.failIfNoSpecifiedTests=false`
(`-Dfrontend.skip=true` reuses the last bundle; one class: `-Dit.test=FixturesIT`). `chrome` = the installed Chrome,
`chromium` (default) = Playwright's own, downloaded to `~/Library/Caches/ms-playwright`; `-Dworkbench.e2e.headed=true` shows
the window; a failed test leaves `target/e2e/<Class>.<method>.zip|png` (`npx playwright show-trace`). In the IDE: the run
configurations in `.run/` (folder *Browser tests*), or `WORKBENCH_E2E=true` in the JUnit template; the bundle must have been
built once (`mvn -pl testrunner-workbench-ui compile`). A test runs against the classpath application, not the exec jar:
smoke-test the jar by hand after dependency changes.

## Server lab and `HapiServerIT`

The server lab (`testrunner-server-lab`) needs Docker but not the Testcontainers environment variables: it starts its HAPI
servers (R4 and R5) with the Docker CLI (`docker compose`, found on the PATH or in `~/.rd/bin` etc.). Only it:
`mvn -B -pl testrunner-server-lab -am verify -Dtest=NoSuchTest -Dsurefire.failIfNoSpecifiedTests=false -Dfailsafe.failIfNoSpecifiedTests=false`
(`-Dlab.versions=R4` for one version); without Docker its tests are skipped (check for `Skipped:` in the summary before
claiming they ran), a Maven run removes the servers it started, not those that were already running. See `testrunner-testing`
› *Server lab*. `HapiServerIT` (Testcontainers, HAPI FHIR R4 + R5 + a second R4) runs only where Docker is reachable, else
its 4 tests are skipped. Only it: the "One IT only" command with `-Dit.test=HapiServerIT`.

## Docker on macOS

With Rancher Desktop or Colima: Testcontainers looks for `/var/run/docker.sock` (Linux and CI
have it); these tools put their socket elsewhere. Then `HapiServerIT` is **skipped and the build stays green**
("Could not find a valid Docker environment"), so check for `Skipped: 4` before claiming it ran. Which tool is in use:
`ls ~/.rd/docker.sock ~/.colima/default/docker.sock` (or `docker context ls`). Set both variables in the shell that
runs Maven:

```sh
export DOCKER_HOST=unix://$HOME/.rd/docker.sock                  # Rancher Desktop
# export DOCKER_HOST=unix://$HOME/.colima/default/docker.sock    # Colima (documented default, untested here)
export TESTCONTAINERS_DOCKER_SOCKET_OVERRIDE=/var/run/docker.sock
```

Details and why: `docs/wiki/build-and-test.md#docker-on-macos`.

Testcontainers' version comes from the Spring Boot BOM (`testcontainers-junit-jupiter`, test scope in
`testrunner-app`); the image tag `hapiproject/hapi:v8.12.0-1` is a constant in `HapiServerIT`.
