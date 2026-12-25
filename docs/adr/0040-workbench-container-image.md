# ADR-0040: The workbench in a container – a second image, a port published on loopback only, and a demo that needs nothing but Docker

**Status: accepted**, implemented 2026-12 (written 2026-12-24; what differs from the text is in *Update 2026-12-24: implemented* and *Update 2026-12-25: the demo works offline* at the end). Part of the [workbench vision](0028-workbench-vision-and-scope.md). Follows the runner's image
([ADR-0015](0015-container-image.md), [ADR-0020](0020-published-images.md)) and meets the security rules of
[ADR-0031](0031-workbench-security.md) at their one real test: a server process that must listen on `0.0.0.0`.

## Context
The workbench is a Spring Boot executable jar ([ADR-0029](0029-workbench-modules-and-layering.md)), and today the only way to run it is to
build it. For the demo and the workshop ([wiki](../wiki/workbench.md)) that is the largest hurdle. A participant needs

* Java 25 and Maven 3.9 (the build refuses anything older), plus the network for Node and npm (the front end is built into the jar);
* a clone, a full `mvn -DskipTests package` (about a minute on a warm machine, much more on a cold one);
* `validator_cli.jar` in the right place, a Docker installation for the two HAPI servers, and `workbench-demo/demo.sh` to start them.

The runner has none of this: it is `docker run ghcr.io/mratzenb/fhir-testrunner:X.Y.Z` ([ADR-0020](0020-published-images.md)). The workbench is a
tool for people who *write* TestScripts and often do not build Java, so it is the one whose distribution should be easy.

A container also exposes what a desktop start hides. The security check ([ADR-0031](0031-workbench-security.md)) refuses every `server.address`
that is not loopback unless `workbench.allow-remote=true` **and** a token is set, because the workbench never terminates TLS. Inside a container
the server *has* to listen on `0.0.0.0` (Docker's port publishing connects to the container's interface, not to its loopback), so the
check will fire. Verified on the current exec jar:

| Start | Result |
|---|---|
| `--server.address=0.0.0.0` | refused at start, with the reason |
| `--server.address=0.0.0.0 --workbench.allow-remote=true --workbench.token=…` | runs; the printed link is `http://127.0.0.1:<port>/?token=…` |
| a request without the cookie | 401 |
| the cookie and `Host: localhost:<port>` | 200 |
| the cookie and `Host: 192.168.1.20:<port>` | 403 (`workbench.allowed-hosts` lets other names in) |

Constraints that carry over: the workbench is a tool for one person on one machine (principle of ADR-0028; hosted multi-user service is a non-goal);
it **ships no Implementation Guide** (principle 6: the engine and the UI know nothing of AT Core, the IG is the user's); files in the workspace are the
truth; the runner's CLI image must not grow an HTTP server (ADR-0029 rejected `--serve`).

## Decision

### 1. A second image from a second Dockerfile, modelled on the runner's
`testrunner-workbench-web/Dockerfile`, built from the executable jar the CI `jar` job already produces – nothing is compiled in Docker
([ADR-0015](0015-container-image.md)). The same stages as `testrunner-app/Dockerfile`:

* `layers` – `java -Djarmode=tools extract --layers` (dependencies, loader, snapshot, application: the 105 MB jar changes in its last layer only);
* `base` – the same Temurin 25 JRE (`eclipse-temurin:…-jre-noble`; the base-image tag of both Dockerfiles is raised together by Dependabot, which gets
  a second `docker` entry for the new folder), user `runner` (10001), `HOME=/home/runner` with `.fhir/packages` and the workspace folder mode 1777 so that any
  `--user` works, `EXPOSE 8100`, the licenses in `/licenses` (the notices of the web module's jar, its own `THIRD-PARTY-NOTICES.txt`, `bom.json` and the
  front end's `bom-npm.json`);
* `validator` – `FROM base`, the pinned `validator_cli.jar` at `/opt/validator` (`ARG VALIDATOR_VERSION`, `VALIDATOR_SHA256`, `ENV WORKBENCH_VALIDATION_VALIDATORJAR`, which is `workbench.validation.validator-jar`), as in ADR-0020;
* `slim` – `FROM base`, **last**, so a plain `docker build` is the workbench without a validator.

The two Dockerfiles repeat their validator pin; the check that already compares `build.yml` with the runner's Dockerfile compares all three.
No shared base image and no `include`: two stable 60-line files are easier to read than an indirection. If a third image ever appears, a common
`base` image is the first refactoring.

### 2. Name, tags, variants
`ghcr.io/mratzenb/fhir-testrunner-workbench`, `linux/amd64` and `linux/arm64`, tags exactly as in ADR-0020 (`X.Y.Z`, `X.Y`, `latest`, `edge`,
`sha-…`; the suffix `-validator` for the second variant). `X.Y.Z` is the workbench without a validator (bring one with `-v …/validator_cli.jar:/opt/validator/validator_cli.jar`
and `VALIDATOR_JAR`, or every validation is shown as *not validated: no validator* – never as valid, [ADR-0035](0035-validating-testscripts-with-a-local-validator.md));
`X.Y.Z-validator` is the one the documentation recommends. The reasons for two variants (licence, size, a validator of the user's own) are the runner's.
The tag, not the POM version, names the images; a push happens only where it does for the runner (`vars.PUBLISH_IMAGES`, `main` and `vX.Y.Z`). The first push of a new
package is private: the maintainer makes it public once.

### 3. A launcher that makes the secure start the easy one
`testrunner-workbench-web/docker/workbench` on the `PATH`, the entry point, in the style of the runner's `testrunner` launcher (through
`/__cacert_entrypoint.sh`, so `USE_SYSTEM_CA_CERTS=1` and `/certificates` work):

1. `WORKBENCH_TOKEN` unset → generate a random one (`od -An -N24 -tx1 /dev/urandom | tr -d ' \n'`, 48 hex characters, allowed by the token's pattern `[A-Za-z0-9._~-]{8,}`);
   set → use it (it is validated by the application as ever). **There is no built-in fixed token**: a well-known default would turn every published port into an open one.
2. Export `SERVER_ADDRESS=0.0.0.0`, `WORKBENCH_ALLOW_REMOTE=true` and `WORKBENCH_WORKSPACE=/workspace` (defaults, as environment variables a user can override), and map the runner's `VALIDATOR_JAR`
   to `WORKBENCH_VALIDATION_VALIDATORJAR` when only the former is set, so the mounts and variables of the runner's documentation work for the workbench too.
3. `exec /__cacert_entrypoint.sh java -jar /app/workbench.jar "$@"`; the application prints `Open http://127.0.0.1:8100/?token=…` as ever. The log is the one place the token is shown
   (`docker logs`, the foreground of `docker compose up`).

`SecurityStartupCheck`, `SecurityFilter` and the token are **not changed**. The container satisfies the rule instead of weakening it: that is what the rule is for.

### 4. What stays true, and what the container adds to ADR-0031
* **Publish on the host's loopback only:** `-p 127.0.0.1:8100:8100`. The compose file and every documented command say so. `-p 8100:8100` would make the workbench reachable from the network
  over plain HTTP, with the token in clear text; the image cannot see how its port is published, so this is a documentation rule, stated prominently, not a technical one.
* The `Host` and `Origin` checks still guard against DNS rebinding and cross-site requests. Reaching the workbench by another name (a proxy, `host.docker.internal`) needs
  `WORKBENCH_ALLOWED_HOSTS=name1,name2`. A TLS-terminating reverse proxy in front remains the answer for any use beyond one machine; the image does not make that a supported setup.
* The workbench sends requests only to the servers of the workspace's profiles ([ADR-0032](0032-workspace-and-server-configuration.md)); that, and not the container, limits what it can reach. In a
  compose network that includes the other services by name, which is the intent.
* Other containers on the network can reach port 8100 but get 401 without the token.

### 5. The workspace, the package cache, the user
* `/workspace` is the working directory and the workspace: `.workbench/workbench.yml`, suites, drafts, `runs/`. Own projects: `-v "$PWD:/workspace" --user "$(id -u):$(id -g)"`.
  Docker on macOS does not keep the owner of files a container user creates on a bind mount; the runner's smoke test already works around it with a volume, and so does the demo (a named volume).
* `/home/runner/.fhir/packages` is the package cache; a named volume keeps it between starts (the first validation downloads the packages and needs the internet).
* An **empty** `/workspace` works: the lists are empty and the first entry saved creates `.workbench/workbench.yml`. The launcher does not fill it; the demo image does (§ 7).
* `stop_grace_period: 40s`: closing the workbench cancels a running run and waits up to 30 s for it (`Runs.close`; reports are written also on a cancel, [ADR-0013](0013-run-control.md)); Docker's default of 10 s would kill a run mid-write.
* `HEALTHCHECK`: a `bash` `/dev/tcp` probe that accepts **any** HTTP status line (a 401 means "up"); the image has no `curl`.
* Memory: the JVM sizes its heap from the container's limit; the validator is a process of its own and takes about 1 GB per FHIR version. The documentation names at least 6 GB for the Docker VM
  for the demo (two HAPI servers about 3 GiB, the workbench, the validator).

### 6. Server addresses inside a container
`localhost` in a container is the container. A workspace written for a host run (`http://localhost:8090/fhir`, the repository's own `.workbench/workbench.yml`) does not work in the demo's compose network,
where the servers are `http://hapi:8080/fhir` and `http://hapi-r5:8080/fhir`. The documentation says it once, plainly, as the runner's CI page does. For the **demo**, the container has its own workspace seed
(§ 7). Letting `baseUrl` read an environment variable would remove the second file, but ADR-0032 limits references to credentials: that stays and is an [open point](#not-done-and-open).

### 7. The demo: a third image and a compose file that needs no clone
AT Core is the user's Implementation Guide, not the product's, so it does **not** go into the workbench images or into a `demo` target of their Dockerfile (the product build would then depend on `testdata/`).
`workbench-demo/Dockerfile` instead:

```
ARG WORKBENCH_IMAGE=ghcr.io/mratzenb/fhir-testrunner-workbench:edge-validator
FROM ${WORKBENCH_IMAGE}
COPY testdata/r4 testdata/r5 /opt/demo/workspace/…     # the AT Core TestScripts, Profiles and Example Instances (2 MB each)
COPY workbench-demo/workspace/ /opt/demo/workspace/    # .workbench/workbench.yml with the compose addresses, the empty workshop suite
COPY workbench-demo/docker/ /usr/local/bin/            # pack-at-core, and the seeding in the launcher's environment (WORKBENCH_SEED)
```

It is published as `ghcr.io/mratzenb/fhir-testrunner-workbench-demo` (`X.Y.Z`, `edge`, `latest`), built `FROM` the validator image **of the same build**, so a demo can never run a different workbench than the product.
The build context is the repository root, with a `Dockerfile.dockerignore` that lets only those folders in.

* **Seeding.** When `/workspace/.workbench/workbench.yml` does not exist and `WORKBENCH_SEED` names a folder, the launcher copies it into the workspace once. Never over an existing workspace.
* **`workbench-demo/docker-compose.yml`**, one self-contained file that uses only published images (the user downloads it, or clones):
  * `pack` – the demo image, one shot: packs `testdata/r4/Profiles` and `testdata/r5/Profiles` into the two small IG packages the lab already uses (`tar` and `bash` are in the base image,
    so the lab's `curlimages/curl` packer is not needed) into two volumes;
  * `hapi`, `hapi-r5` – `hapiproject/hapi` in the release `HapiServerIT` and the lab use, settings and package installation as `testrunner-server-lab/docker-compose.yml`, **not published** to the host
    (the workbench reaches them by name; a published port is one `ports:` away for those who want to use them from a browser);
  * `ready` – `curlimages/curl` waits for both `/fhir/metadata` (HAPI's image is distroless, ADR-0015);
  * `workbench` – the demo image, `127.0.0.1:${WORKBENCH_PORT:-8100}:8100`, volumes `workspace` and `fhir-packages`, `stop_grace_period: 40s`; `docker compose up` shows the link.

  `docker compose up` is the whole instruction: *Docker, one file, the link in the log*. Teardown is `docker compose down -v`.
* **The two seeds stay in step.** The repository's `.workbench/workbench.yml` (host run, `localhost`) and the demo's differ in the server addresses only. A unit test in `testrunner-workbench`
  loads both through the workspace reader and asserts that, apart from `baseUrl`, they are equal; a second one checks that the HAPI tag in `docker-compose.yml`, the lab's and the demo's is the same
  (what `smoke-test-image.sh` already extracts for the runner).
* `workbench-demo/demo.sh` and `screenshots.sh` stay: they are what a *developer* of the workbench uses, with the jar from the working tree.

### 8. CI and the tests of the image
`image.yml` gets legs next to the runner's: a matrix of `{runner, workbench} × {slim, validator}` plus the demo leg. All legs build from the artefact of the `jar` job (it uploads the web module's jar and notices too).
Pull requests build and test, push nothing.

* `ci/smoke-test-workbench-image.sh <image> slim|validator`, in the style of `smoke-test-image.sh`: runs as `12345:12345` on a volume; the licenses and notices are there; the log has the link; without the token
  the answer is 401, with it 200 and a CSP with a nonce; a foreign `Host` is 403; a SIGTERM ends the container within the grace period; the slim image holds no validator. The validator variant also proves
  that validation runs (as ADR-0020): a run of the AT Core negative control against a HAPI server it starts is **red**.
* `ci/smoke-test-workbench-demo.sh`: `docker compose up -d` with the image just built (`WORKBENCH_DEMO_IMAGE`), the REST API with the token from the log starts the `at-core-r4` and `at-core-r5` runs
  and waits for them: **green**; the negative control TestScript alone: **red**. That is the demo's whole promise, checked before an image is published.
* The browser test `WorkbenchDocsIT` already works against any running workbench (`WORKBENCH_DOCS_LINK`): a manual `screenshots` run against the demo container shows the same screens; it is not part of CI.
* `docs/wiki/workbench.md` gets *Quick start with Docker* before *Build it*; [build-and-test](../wiki/build-and-test.md), the skill `testrunner-build-and-run` and the README learn the commands.

## Alternatives
* **One image for the runner and the workbench** (`--serve` in `testrunner-app`). Rejected as in ADR-0029: the CLI image, a pipeline's job container, would get an HTTP server and the front end, for no user.
* **`spring-boot:build-image` / Jib.** Rejected as in ADR-0015: a Docker-less build is not needed (CI has Docker), and the layout, user and launcher would be the buildpack's.
* **Build the jar inside Docker** (multi-stage with Maven and Node). It would let a participant build from a clone without any tool, but every build downloads Node and npm and Maven's world again, takes minutes, and duplicates what CI
  does; the published image makes it unnecessary.
* **A `demo` target in the product Dockerfile / AT Core baked into the workbench image.** Rejected: principle 6 – the product names no IG – and `testdata/` would become an input of the product's build.
* **A fixed, well-known token, or none, inside the container.** Rejected: with `-p 8100:8100` – the first thing someone types – it makes the workbench, which sends requests with credentials and writes files, open to the network.
  A random token per start costs one copied link.
* **Listening on loopback inside the container and `network_mode: host`.** Linux only (Docker Desktop's "host" is its VM), and it would put `localhost:8090` back in the demo's workspace by accident of the platform.
* **`network_mode: "service:hapi"` so that `localhost` works.** A trick that breaks with the second server and hides the real address from the user, who must know that `http://hapi:8080/fhir` is the server.
* **Extending the lab's compose file.** It is a test fixture: it mounts the repository (`../testdata/…`) and publishes ports for the host. The demo's file has to work without a clone and without a mount; the HAPI settings are repeated,
  and the tag check of § 7 keeps them from drifting.
* **A dev container or Codespaces.** Needs a GitHub account and a cloud machine, and the engine would run where the servers under test are not; an addition for later, not a replacement.
* **The jar as a release download.** Still needs Java 25.
* **HAPI and the workbench in one container.** Two processes in one container, one image with both licences and release cycles, no way to point the workbench at the user's own server.

## Consequences
* A participant needs Docker and a file: `docker compose up`, copy the link, work. No Java, Maven, Node, clone or validator download (the validator comes in the image; its packages download on first use).
* The product gets two more images, the demo a third. CI grows from two legs to five; the demo leg is the longest (HAPI start, a run of both suites). The jar is platform-independent, so the arm64 leg only copies.
* The security rule is kept as it is and the container takes the secure road by default (random token). The new risk is a documentation rule – the loopback publish – that an image cannot enforce.
* Two workspace seeds that differ in two lines; a test keeps them honest.
* The demo needs the internet at first use (packages for the validator) and about 6 GB for the Docker VM; the runner's other users are not affected.
* The documentation's screenshots can be reproduced against a container, which makes them independent of the author's machine; that is not done in CI.
* `testrunner-workbench-web` gains a Dockerfile, a launcher, a `.dockerignore`; nothing in the Java code changes, no module is added, the architecture test is unaffected.

## Not done, and open
* **`baseUrl` from the environment** (`${HAPI_R4_URL:http://localhost:8090/fhir}`) would make one seed enough and let users point the demo at their own server. ADR-0032 keeps references to credentials; to be decided there.
* **An offline demo.** Done: [Update 2026-12-25](#update-2026-12-25-the-demo-works-offline).
* **The printed link uses the container's port.** `-p 127.0.0.1:9000:8100` shows `…:8100/?token=…`; the page still works at port 9000 (the checks use the host *name*), but the link is wrong. The launcher could honour a `WORKBENCH_PUBLIC_PORT`.
* **The demo compose file as a release asset**, so that no clone is needed at all (`curl -O …/docker-compose.yml`); an OCI artefact for `docker compose -f oci://…` is possible later.
* **Remote use behind a TLS proxy** is allowed by the settings and described in a paragraph, but not tested or supported.
* **External generators** ([ADR-0037](0037-external-generators.md)) that are processes or services of their own are not in the image; a generator in a compose file next to the workbench is a user's setup.
* **A signed image and a verified SBOM** beyond what the runner's images have (provenance and SBOM at push): the same as ADR-0020, no more.
* **Windows with PowerShell:** the compose file and `docker run` lines are shell-neutral; the launcher is Linux inside the image, so a checkout with CRLF line endings must not touch `docker/` (`.gitattributes`, as the runner's launcher).

## Implementation plan (when accepted)
1. `testrunner-workbench-web/Dockerfile`, `docker/workbench`, `.dockerignore`, `ci/smoke-test-workbench-image.sh`, the `image.yml` matrix, Dependabot, the licenses step in the `jar` job.
2. `workbench-demo/Dockerfile`, the seed, `docker-compose.yml`, the two drift tests, `ci/smoke-test-workbench-demo.sh`.
3. The wiki (*Quick start with Docker*), the README, `build-and-test`, the skills, ADR-0020 and ADR-0031 get an update note, the CHANGELOG a line.

## Update 2026-12-24: implemented
All three steps of the plan are in, as phase P4 of [ADR-0028](0028-workbench-vision-and-scope.md): the image, the demo, the CI legs, the tests and the documentation. Nothing in `testrunner-workbench*/src/main`, the front end or the web module's
configuration changed; `SecurityStartupCheck`, `SecurityFilter` and the token are as they were.

**What was built.**
* `testrunner-workbench-web/Dockerfile` (stages `layers`, `base`, `validator`, `slim` last; the same base tag as the runner's, the same `VALIDATOR_VERSION` and `VALIDATOR_SHA256`, `EXPOSE 8100`, the health check, `/licenses`), the launcher
  `docker/workbench`, `.dockerignore`. The launcher is as § 3 says; its variables were checked against the application, not taken from the text: `SERVER_ADDRESS`, `WORKBENCH_ALLOW_REMOTE`, `WORKBENCH_TOKEN`, `WORKBENCH_WORKSPACE`,
  `WORKBENCH_VALIDATION_VALIDATORJAR` and `WORKBENCH_ALLOWED_HOSTS` bind (Spring's relaxed binding; `SERVER_PORT` too, and the health check follows it). `WORKBENCH_SEED` is checked in the launcher: a folder that is
  not one is refused with a message.
* `workbench-demo/Dockerfile` with `Dockerfile.dockerignore` (build context: the repository root), the seed `workbench-demo/workspace/.workbench/workbench.yml`, `docker/pack-at-core`, `docker-compose.yml` (`pack`, `hapi`, `hapi-r5`, `ready`,
  `workbench`, as § 7: published images only, the port `127.0.0.1:${WORKBENCH_PORT:-8100}:8100`, `stop_grace_period: 40s`, named volumes), and the two drift tests in `testrunner-workbench`: `DemoWorkspaceSeedTest` (the two workspace files are
  equal apart from the server addresses, read through `WorkbenchStore`; the demo seed names the compose services; every suite of the seed is copied into the image) and `HapiImageTagTest` (one HAPI release in the three compose files).
* `ci/smoke-test-workbench-image.sh <image> slim|validator` and `ci/smoke-test-workbench-demo.sh`; `image.yml` with the matrix `{runner, workbench} × {slim, validator}`, the jobs `demo` and `demo-publish`, the `jar` job handing on the web module's
  jar, notices and SBOMs and comparing the validator pin of both Dockerfiles with `build.yml` (version and checksum); a `docker` entry in `.github/dependabot.yml`.
* The wiki (*Quick start with Docker* before *Build it*, which is the former *Start it*; the workshop checklist and the troubleshooting table), `build-and-test` (*Workbench image*), the README, `workbench-demo/README.md`, the skill
  `testrunner-build-and-run`; update notes in ADR-0020 and ADR-0031. The CHANGELOG line, the skills `testrunner-workbench` and `testrunner-overview` and the note in ADR-0028 are made with the workbench's other changes.

**What differs from the text above.**
* **`bom-npm.json`** is made by the front end's module, not the web module's, so the web module's `target/` does not hold it. The `jar` job copies it next to `bom.json` and the Dockerfile copies `target/bom*.json` (a local build without it still builds);
  `ci/smoke-test-workbench-image.sh` insists on it.
* **The empty workshop suite** is not duplicated in the seed: the Dockerfile copies `workbench-demo/workshop-r4` to `/opt/demo/workspace/workbench-demo/workshop-r4`, the path the workspace file names. The seed has the paths of the repository, which is why the two
  workspace files can be equal apart from `baseUrl`; the notes of the servers are equal too, so they still name the lab's compose command.
* **The demo leg is two jobs**: `demo` (after `jar`; builds the validator image and the demo image with the Docker of the runner, so the demo image can start `FROM` a local image, and runs the smoke test; pushes nothing) and `demo-publish` (after `image` and `demo`,
  only where the runner's images are published; builds `FROM` the `sha-<commit>-validator` image in GHCR). A pull request tests the demo in parallel to the matrix and needs no registry.
* **The compose file** passes `WORKBENCH_TOKEN` (empty: a random one) and names the image by `WORKBENCH_DEMO_IMAGE`, default `…-demo:edge` (the tag that exists after the first push to `main`; a release names its version). The project is named `workbench-demo`.
* **The line endings** of `docker/` need no new rule: `* text=auto eol=lf` in `.gitattributes` already covers the launcher, as it does the runner's.
* **Memory** is higher than the text said: measured, one HAPI server is 0.9–1.6 GB, the workbench with one validator 1.2 GB, so the whole demo is about 5 GB. On a Docker VM of 5.9 GB that also held another container of 1.1 GB the kernel stopped the R5 server
  (the run ended `error`, `UnresolvedAddressException`). The documentation says 6 GB for the demo alone and 8 GB with other containers.

**What was verified** (Rancher Desktop, linux/arm64, on the executable jar built 2026-12-24 10:51):
* Both images build from the Dockerfiles; the validator pin is the runner's (the checksum is verified by `ADD --checksum`). `ci/smoke-test-workbench-image.sh` passes for **slim** and **validator**: the licenses and SBOMs; the log has the link with a token of 48 hex characters; 401 without the cookie,
  200 with it; `Set-Cookie` is `HttpOnly; SameSite=Strict`; the page has a CSP with a nonce and no `unsafe-inline`; a foreign `Host` and a foreign `Origin` are 403; the container is healthy; an empty workspace works; `WORKBENCH_TOKEN` is used and a short one is refused;
  `VALIDATOR_JAR` is mapped; `WORKBENCH_SEED` fills an empty workspace once and never one that has its file; SIGTERM ends the container in 1–2 s with exit code 143; the slim image has no validator. The validator image ran AT Core R4 through the REST API against a HAPI server it
  started: create and update **pass**, the negative control **fails**.
* The demo: the compose file is valid; `pack`, both HAPI servers with AT Core installed, `ready` and the seeded `workbench` start in that order, the port is published on `127.0.0.1` only, the seed is in the workspace; at-core-r4 (create and update) is **green** and the negative control **red** against `hapi`,
  at-core-r5 is **green** against `hapi-r5`, `docker compose stop` ends the workbench in 1 s (exit code 143). The two drift tests were compiled with `-Werror -Xlint:all` and run, outside Maven – and then in the Maven build of the whole P4 tree (`mvn -B verify`), where they pass.

**Verified afterwards, with a Docker VM of 8 GB** (the same day, on the executable jar of the P4 tree, both images built from it): the whole of `ci/smoke-test-workbench-demo.sh` in one run – `docker compose up` of both HAPI servers and the workbench, the link with a random token, the port on `127.0.0.1` only, 401 without and 200 with the token, the seeded suites and servers, the managed validator, `at-core-r4` and `at-core-r5` (create and update, with profile validation) **green**, the negative control **red** – and the compose project removed again.

**What was not verified.**
* The workflows have not run on GitHub (they were parsed, no more); the arm64 images, `demo-publish`, the tag `sha-<commit>-validator` it relies on, the publication to GHCR and its visibility (the first push of a package is private), Dependabot's new entry.
* The screenshots against a container (`WORKBENCH_DOCS_LINK`); a checkout with CRLF; a TLS proxy in front; a run behind a company CA (`USE_SYSTEM_CA_CERTS`).

**Still open** (as in *Not done, and open*): `baseUrl` from the environment, the printed link with another port. New: the HAPI servers of the demo could be given a smaller heap (`JAVA_TOOL_OPTIONS`) to fit a 6 GB VM with other containers; untried.

## Update 2026-12-25: the demo works offline
**The decision.** The **demo image** holds the FHIR packages; the two product images do not. A user of the product has packages of their own and a volume for them; the demo has a known workspace, and its first validation must not depend on the network of
a seminar room. It is the one demo image, not a variant: nobody has to choose, and the packages add about 60 MB to a pull (560 MB on the disk).

**Which packages: what the demo names, no more.**
* What the validator takes by itself for R4 and for R5: the core package, terminology, extensions.
* What the IG entries of the workspace seed name: the **published** AT Core packages, with what they depend on. The workshop checks and binds them.
* **Not a ballot or CI build.** Its content changes while it has the same name (`#current`), or it is replaced within weeks. A published version never changes, so the image stays right when the next one appears. `DemoWorkspaceSeedTest` refuses a package without a full version.
* The profiles the exercises are validated against are files of the seed (`testdata/*/Profiles`), not a package.

There is **no list of packages** in the Dockerfile: the validator picks some of them itself (the latest `hl7.terminology` and `hl7.fhir.uv.extensions`), so a list would be incomplete, or wrong with the next release of the validator.

**How.**
* A stage of `workbench-demo/Dockerfile` runs `docker/fill-package-cache`: it starts the validator for R4 and for R5 with the arguments of the workbench and the packages that `workbench.yml` names. The second run has no network (`RUN --network=none`) and fails the build
  if something is missing. The stage runs on the platform of the builder (`$BUILDPLATFORM`), because packages are the same everywhere and a validator under emulation is slow.
* `docker-compose.yml` has **no volume `fhir-packages`** any more. An existing volume hides what a newer image holds at that place. The price: a package that a participant adds is downloaded again after `docker compose down`.
* `ci/smoke-test-workbench-demo.sh` runs the whole demo with a DNS server that does not answer, for HAPI too, checks that `packages.fhir.org` cannot be reached, and checks the published IGs besides the runs.

**What this means.**
* Two builds can hold different versions of the packages the validator picks, as two first starts could before. The image tested in a pull request and the one published later are built separately; each is proven complete by its own build.
* A build of the demo image needs the internet and takes a few minutes longer. A changed TestScript or fixture does not download the packages again; a changed `workbench.yml` or a new workbench image does.

**What was verified.** The validator release that the image pins, with a package cache and no network: it validates with R4, R5 and the published AT Core R4 package, and takes the cached versions where it cannot ask for the latest. Without `hl7.terminology` or without the package
of an IG entry it ends with an error, and so does `fill-package-cache`. The workbench on the seed without a network: the check of the published AT Core R4 entry is complete from the cache, the managed validator proves R4 and R5.

**What was not verified** when this was written: the build of the image and the smoke test (they run in CI), and a network that drops packets instead of refusing them, where the validator may wait for a timeout before it uses the cache.
