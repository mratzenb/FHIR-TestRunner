---
name: testrunner-build-and-run
description: How to build, test and run the FHIR TestScript Runner (TestRunnerOnJava) – Maven commands, how to find and select a JDK 25 and Maven 3.9, running single tests and the opt-in real-validator IT, starting the exec jar with dev configs, and the POM conventions (BOMs, version properties, enforcer, test-jar). Use before running mvn or java, or when editing a pom.xml.
---

# Build and run

Read when the task needs it: [front end, browser tests, server lab, Docker](references/optional-tests.md) ·
[POM conventions](references/pom.md) · CI jobs, container images, raising the validator: `docs/wiki/build-and-test.md`,
publishing: ADR-0020 and ADR-0040, use in other pipelines: `docs/wiki/ci-integration.md`.

## Toolchain

Requirements are enforced: Java ≥ 25, Maven ≥ 3.9 (wrong ones stop the build at `enforce`). `mvn` below means a
Maven ≥ 3.9 that runs on a JDK 25 or newer. The repository has no Maven wrapper and the install locations differ per
machine, so **find them, do not assume them**. CI uses Temurin 25 (`actions/setup-java`).

1. See what the shell has: `mvn -v` prints the Maven version and the JDK it runs on (`Java version: …`). If that
   says Java 25+ and Maven 3.9+, you are done. A `JAVA_HOME` that is already set may name an older JDK (e.g. 17 or
   21), and `mvn -v` then fails the requirement or shows the wrong one.
2. Otherwise select a JDK 25 by setting `JAVA_HOME` for the command (every tool call starts a fresh shell, so set it
   in the same call as `mvn`):

   | Where the JDK is | How |
   |---|---|
   | macOS, registered with the system | `export JAVA_HOME=$(/usr/libexec/java_home -v 25)`; `/usr/libexec/java_home -V` lists what is installed |
   | Linux, from a package | `export JAVA_HOME=/usr/lib/jvm/<jdk-25 folder>`, e.g. `temurin-25-jdk-amd64`; `ls /usr/lib/jvm` shows the names |
   | SDKMAN | `sdk install java 25-tem`, then `sdk use java 25-tem` (it sets `JAVA_HOME` and `PATH`) |
   | Unpacked anywhere (a tools folder, a download) | the folder that contains `bin/java`; in a macOS `.tar.gz` that is `<folder>/Contents/Home` |

   Check it with `"$JAVA_HOME/bin/java" -version` before building.
3. If `mvn` is missing, or runs another Maven than you want (a wrapper script or shell function, an `M2_HOME` that
   points elsewhere), call the Maven you want by its full path instead: `/path/to/apache-maven-3.9.x/bin/mvn -B verify`
   (`unset M2_HOME` first if the script insists on it).

```sh
export JAVA_HOME=<JDK 25 home, see above>
mvn -B verify          # or the full path of a Maven 3.9, see 3.
```

If there is no JDK 25 on the machine, install one (e.g. Temurin 25) or ask the user where it is; do not put a
machine's paths into this skill, a README or a script.

Offline (`-o`) works only once all dependencies and plugins are in the local repository.

## Commands

| Goal | Command (`mvn` as described above) |
|---|---|
| Everything: compile, unit tests (surefire `*Test`), ITs (failsafe `*IT`) | `mvn -B verify` (a few minutes, no FHIR server; the first build needs the network, see [front end](references/optional-tests.md)) |
| **Every test there is in one command**: also the browser tests and `RealValidatorIT` (validator jar: `validator_cli.jar` in the repo root, or `-Dvalidator.jar=`; the build stops at the start if it is missing; ~4 min; `HapiServerIT`/server lab when Docker is reachable) | `mvn -B -Pfull verify` |
| Jar without tests | `mvn -B -DskipTests package` |
| One module and what it needs | `mvn -B -pl testrunner-validation-cli -am test` |
| One test class | `mvn -B -pl testrunner-core -am test -Dtest=OperationsTest -Dsurefire.failIfNoSpecifiedTests=false` |
| One IT only | `mvn -B -pl testrunner-app -am verify -Dtest=NoSuchTest -Dsurefire.failIfNoSpecifiedTests=false -Dit.test=EndToEndIT -Dfailsafe.failIfNoSpecifiedTests=false` |
| With the real HL7 validator (`RealValidatorIT`, both modes, ~1 min) | `VALIDATOR_JAR=/path/to/validator_cli.jar mvn -B verify` (get the version CI pins, `VALIDATOR_VERSION` in `.github/workflows/build.yml`: `curl -fsSL -o /tmp/validator_cli.jar https://github.com/hapifhir/org.hl7.fhir.core/releases/download/<version>/validator_cli.jar`; a `validator_cli.jar` in the repository root is git-ignored and the default of `docker-compose.yml`) |

`RealValidatorIT` is skipped unless `VALIDATOR_JAR` is set; the skip in the summary is expected.

* `-Dfrontend.skip=true` leaves out the npm build of `testrunner-workbench-ui` (no UI in the jar; the Java tests do not need
  it).
* Tests that need more are **skipped** without it and the build stays green, so look for `Skipped:` before you claim that
  they ran: `HapiServerIT` and the server lab need Docker (on macOS often `DOCKER_HOST`), the browser tests `-Pe2e`.
* After changing dependencies, start the executable jars by hand: a test-scoped declaration once dropped a library from the
  jar while every test passed.

## Running the application

```sh
java -jar testrunner-app/target/testrunner-app-0.1.0-SNAPSHOT-exec.jar --config=config/dev-r4.yml
#   --testrunner.validation.mode=process   one validator process per validation (default: server)
#   --novalidator                          no profile validation
#   --check                                load + check the TestScripts only, no server, nothing sent
#   --testscript='*update*' --test=Read    only these TestScripts (file name, name, url) / tests (name), globs
#   --list                                 print what would run (with the selection), send and write nothing
#   zsh: quote '--testrunner.suites[0].base-dir=…' – unquoted [0] is a glob ("no matches found")
#   --testrunner.<property>=<value>        any property, see testrunner-configuration
```

* The dev configs read `VALIDATOR_JAR` from the environment and expect a FHIR server at
  `http://localhost:8080/fhir` (`dev-all.yml` also `8081` for R5 and `8082`, a second R4 for `several-servers`):
  `docker run -p 8080:8080 -e hapi.fhir.fhir_version=R4 hapiproject/hapi:v8.12.0-1`.
* `config/negative-control.yml` is **expected to FAIL** (proves validation runs).
* Results: `target/testrunner-results/run_<timestamp>/` with the dev configs (`testrunner-results/` otherwise).
* Exit codes: 0 pass, 1 fail/error, 2 invalid configuration or not started, 3 skipped (default: only when every TestScript
  was; `testrunner.exit-on-skip=all|any|never`, `RunCommand.exitCode`).
* The app module builds a plain library jar and `*-exec.jar` (Spring Boot, classifier `exec`).

The workbench:
`java -jar testrunner-workbench-web/target/testrunner-workbench-web-0.1.0-SNAPSHOT-exec.jar --workspace=<dir>`, then open the
printed link.

## POM, in short

* Versions of third-party libraries come from the BOMs of Spring Boot and HAPI FHIR; everything else, plugins included, is a
  property in the root POM. **Module POMs declare no versions.**
* Compiler: `release 25`, `--limit-modules java.se`, `-Xlint:all,-processing,-serial`, `-Werror`.
* `testrunner-test-support` is a test-jar, only in test scope (the enforcer checks it).
* A new module goes into `<modules>` and `dependencyManagement`. The coverage report covers only direct dependencies, so the
  module is one of `testrunner-app` (or of `testrunner-workbench-web`) too. Details: [POM conventions](references/pom.md).

## CI, in short

`build.yml` runs `verify`, `real-validator` and `browser` for a pull request and for `main`; together they run every test.
`image.yml` builds and tries the images and publishes only if `PUBLISH_IMAGES` is `true`; its actions are pinned to a commit.
The validator's version and checksum are in three places that must agree, the HAPI image tag in the compose files and in
`HapiServerIT.IMAGE`.

## Typical failures

| Symptom | Cause |
|---|---|
| `/bin/mvn: no such file`, or `mvn` not found | the shell's `mvn` is a broken wrapper or missing; call a Maven 3.9 by its full path (Toolchain, step 3) |
| Build stops at `enforce` | wrong JDK (`JAVA_HOME`) or Maven, or test-support used outside test scope |
| `warnings found and -Werror specified` (German: `Warnungen gefunden und -Werror angegeben`) | a compiler warning, e.g. a raw type or an unchecked cast; `[WARNING]` lines above name it |
| `package com.sun... is not visible` | JDK-specific API used; only Java SE is allowed (use Jetty for HTTP servers in tests) |
| `ArchitectureTest` fails | a module boundary was crossed, see `testrunner-overview` |
| `No tests matching pattern` | `-Dtest`/`-Dit.test` without the matching `failIfNoSpecifiedTests=false` |
| `-pl <module>` alone fails with `HAPI-1680 … structure JAR` or `POM … is invalid` | without `-am`, the other modules come from the local repository – possibly an old `mvn install`. Always `-pl <module> -am` |

Node or npm fails: [front end](references/optional-tests.md).
