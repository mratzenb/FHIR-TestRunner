# The image and the demo

**In a container (ADR-0040):** `docker compose up` in `workbench-demo/` (HAPI R4+R5 with AT Core, the demo image,
`127.0.0.1:8100` only; the link is in the log; about 6 GB for the Docker VM). Images
`ghcr.io/mratzenb/fhir-testrunner-workbench[:X.Y.Z[-validator]]`, built from `testrunner-workbench-web/Dockerfile`; the
launcher `docker/workbench` makes a random token, sets `SERVER_ADDRESS=0.0.0.0` and `WORKBENCH_ALLOW_REMOTE=true`, maps
`VALIDATOR_JAR`, and fills an empty workspace from `WORKBENCH_SEED`. The security check is satisfied, not changed. In a
container `localhost` is the container: the demo seed (`workbench-demo/workspace/.workbench/workbench.yml`) names
`http://hapi:8080/fhir` and `http://hapi-r5:8080/fhir`, and `DemoWorkspaceSeedTest` keeps it equal to the root
`.workbench/workbench.yml` apart from `baseUrl`. Commands: `testrunner-build-and-run`.

**The demo image works offline**: it holds the FHIR packages, filled at its build by `workbench-demo/docker/fill-package-cache` from the
validator's own picks and the `package:` entries of the seed – no list to maintain. A second run with `--network=none` proves it, and
`ci/smoke-test-workbench-demo.sh` runs the demo without DNS for the internet. Only packages with a full version go into the seed, never `#current` or
`#dev` (`DemoWorkspaceSeedTest`). No volume over `/home/runner/.fhir/packages` in the demo's compose file: an old one would hide the
packages of a new image. The product images hold no packages.

**The demo** (workshop, AT Core R4 + R5 against HAPI): `workbench-demo/demo.sh hapi|workbench|down|check` – the lab's compose
file (R4 :8090, R5 :8091), the **repository root as workspace** with a versioned `.workbench/workbench.yml` (servers
`hapi-r4`/`hapi-r5`, suites `first-failure`, `at-core-r4`, `at-core-r5`, empty `workshop-r4`, the published AT Core 2.0.0 packages as unbound
IG entries; `runs/`, `.workbench/explore|drafts` are git-ignored), the page `docs/wiki/workbench.md` (tour, 22 screenshots in
`docs/wiki/images/workbench/`, workshop script), `workbench-demo/screenshots.sh` (fresh HAPI + a copy of the workspace at
`/tmp/workshop` + the workbench + `WorkbenchDocsIT`; `MVN=` if `mvn` is not on the PATH). The repository's TestScripts use
the AT Core **2.1.0** canonicals, which each suite's own `Profiles/` folder defines – the published 2.0.0 package has others
(so it is *not* bound by default); select `*Create, *Update` for a green run, `*Negative*` for the negative control (red on
purpose). A bash script started from zsh does not see zsh functions (e.g. one that wraps `mvn`).

**The exercise for newcomers**: the suite `workbench-demo/first-failure` and the page `docs/wiki/fhir-testing.md`. The fixture and one
assertion are **wrong on purpose** – do not "fix" them. `FirstFailureExerciseTest` does the exercise through the API and checks that the
page quotes the messages of the runs and the TestScript as they are; `AtCoreProfilesIT` has HAPI refuse the fixture and accept the corrected one. A
new suite of the demo goes into both workspace files, `workbench-demo/Dockerfile` and its `.dockerignore`.

`java -jar testrunner-workbench-web/target/…-exec.jar --workspace=<dir>`, open the printed link. `npm run dev` in the UI
module proxies `/api` to it.
