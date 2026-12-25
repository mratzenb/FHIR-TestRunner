# FHIR TestScript Runner (Java)

> [!WARNING]
> **This is still an early PoC** \
> In the near future this will be moved into the [HL7 Austria GitHub Group](https://github.com/HL7Austria)

Executes FHIR® `TestScript` resources (R4 and R5, R6-ready) against a FHIR server and reports the results as
JUnit XML, text summary, JSON, FHIR TestReports and an HTML page, with a full log and a communication log of every
request. Java re-design of the Python proof of concept [HL7-AT-TestFhiry-TestRunner](https://github.com/HL7Austria/HL7-AT-TestFhiry-TestRunner).

## Quick start

Requirements: Java 25, Maven 3.9+. For profile validation the HL7 Validator CLI (`validator_cli.jar`).

```sh
mvn verify                                   # build, unit tests, integration tests (no FHIR server needed)
VALIDATOR_JAR=/path/to/validator_cli.jar mvn verify   # additionally with the real validator, both modes
mvn -Pfull verify                            # every test in one command: also the real validator (validator_cli.jar in this folder) and the workbench in a browser

# run the AT Core R4 TestScripts against a local server (the validator keeps running as a server)
export VALIDATOR_JAR=/path/to/validator_cli.jar
java -jar testrunner-app/target/testrunner-app-0.1.0-SNAPSHOT-exec.jar --config=config/dev-r4.yml

# with one validator process per validation instead
java -jar testrunner-app/target/testrunner-app-0.1.0-SNAPSHOT-exec.jar --config=config/dev-r4.yml --testrunner.validation.mode=process

# without profile validation
java -jar testrunner-app/target/testrunner-app-0.1.0-SNAPSHOT-exec.jar --config=config/dev-r4.yml --novalidator

# only check the TestScripts: load, check, validate them – no FHIR server needed, nothing is sent
java -jar testrunner-app/target/testrunner-app-0.1.0-SNAPSHOT-exec.jar --config=config/dev-r4.yml --check

# run only some TestScripts (file name, TestScript.name or url) and tests (name); --list shows what would run
java -jar testrunner-app/target/testrunner-app-0.1.0-SNAPSHOT-exec.jar --config=config/dev-r4.yml \
  --testscript='*update*' --test=UpdatePatient --list
```

A local HAPI server: `docker run -p 8080:8080 -e hapi.fhir.fhir_version=R4 hapiproject/hapi:v8.12.0-1`.

In a container, together with HAPI FHIR (after `mvn -DskipTests package`; details in
[Build and test › Container image](docs/wiki/build-and-test.md#container-image)):

```sh
docker compose run --rm testrunner --config=config/dev-r4.yml --novalidator
```

In the pipeline of another project: the images `ghcr.io/mratzenb/fhir-testrunner` (with and without the HL7 validator),
a GitHub Action and a GitLab CI template, see [CI integration](docs/wiki/ci-integration.md).

Writing a TestScript of your own: start with the walk-through in [docs/wiki/samples.md](docs/wiki/samples.md).

New to testing FHIR servers: [docs/wiki/fhir-testing.md](docs/wiki/fhir-testing.md) explains the idea on one page and has a first
exercise in the workbench.

### The workbench

A local web application, in modules of their own, to see what a server answers and what an expression or an assertion makes of
it, to configure the servers and the IGs to test against, and to **author** – add, edit, check and validate TestScripts and their fixtures,
generate a draft from an exchange – and to **run** them: choose suites, a server and a selection, see what would run, start, watch it live, cancel, and read the result, every exchange, the report and the configuration the run ran with ([ADR-0028](docs/adr/0028-workbench-vision-and-scope.md)). Nothing but the Java build is needed: `mvn verify` installs the Node it builds the front end with.

```sh
mvn -DskipTests package
java -jar testrunner-workbench-web/target/testrunner-workbench-web-0.1.0-SNAPSHOT-exec.jar --workspace=my-workspace
#  … The workbench is running. Open http://127.0.0.1:8100/?token=…   (open that link: it carries the access token)
```

It listens on loopback only and needs the token of the link; servers (credentials as references to environment variables, never
values), IG entries, suites and attached validators are kept in `my-workspace/.workbench/workbench.yml`; TestScripts and fixtures are written
into the suites' folders after they pass the checks of a run and the validator, drafts wait in `my-workspace/.workbench/drafts/`. A run is the runner's own and writes its usual folder, `my-workspace/runs/run_<timestamp>/`, with one file more – `effective-config.yml`, the configuration it ran with, which `java -jar testrunner-app.jar --config=…/effective-config.yml` repeats from a command line; the runs of a command line that write there show up in the history. To validate, set
`workbench.validation.validator-jar` or attach a running validator. Details:
[workbench modules](docs/wiki/modules/testrunner-workbench-web.md), [security](docs/adr/0031-workbench-security.md).
`-Dfrontend.skip=true` skips the front end for Java-only work (the jar then has no UI).

**A guided tour with screenshots – and a demo you can run in a workshop** – is [docs/wiki/workbench.md](docs/wiki/workbench.md): HAPI FHIR R4 and R5 with the AT Core profiles
(`workbench-demo/demo.sh hapi`), the repository as the workspace, and the AT Core TestScripts to explore, validate, generate and run.

**With Docker, nothing else is needed** – no Java, Maven, Node, clone or validator download. One file starts HAPI FHIR R4 and R5 with AT Core and the workbench with the HL7 validator
([Quick start with Docker](docs/wiki/workbench.md#quick-start-with-docker)); the link to open is in the log:

```sh
curl -O https://raw.githubusercontent.com/mratzenb/FHIR-TestRunner/main/workbench-demo/docker-compose.yml
docker compose up
```

The image alone, for a project folder of your own: `docker run --rm -p 127.0.0.1:8100:8100 -v "$PWD:/workspace" --user "$(id -u):$(id -g)" ghcr.io/mratzenb/fhir-testrunner-workbench:latest-validator`
(`…-workbench:X.Y.Z` is the same without the validator). **Publish the port on the loopback only** (`127.0.0.1:8100:8100`, never `8100:8100`): the workbench speaks plain HTTP and the token is in the link.
Build and test the images: [Build and test › Workbench image](docs/wiki/build-and-test.md#workbench-image), [ADR-0040](docs/adr/0040-workbench-container-image.md).

Results go to `target/testrunner-results/run_<timestamp>/` (`junit.xml`, `summary.txt`, `result.json`, a FHIR
`TestReport` per TestScript in `testreports/`, `report.html` to read in a browser, `testrunner.log`, `communication/`).
Exit code: 0 passed, 1 failed/errors, 2 invalid configuration, 3 everything skipped (nothing tested;
`testrunner.exit-on-skip`). A check (`--check`) writes `check_<timestamp>/` without TestReports and communication;
exit code 1 means a TestScript has problems.

## Project layout

```
pom.xml                                 parent: modules, BOMs, version properties
testrunner-core/                        engine, version-neutral model, HTTP, reports, ports – no Spring, no HAPI
testrunner-fhir-hapi/                   generic TestScript mapping and FHIRPath on HAPI FHIR
testrunner-fhir-r4/  testrunner-fhir-r5/   one FHIR version each (FhirContext + dialect)
testrunner-validation-cli/              profile validation with validator_cli.jar (process, server or attach mode)
testrunner-spring-boot-autoconfigure/   pre-defined Spring configuration (testrunner.* properties)
testrunner-app/                         executable jar, Dockerfile, end-to-end ITs, architecture rules
testrunner-workbench-generator-api/    the contract of a generator of TestScripts and fixtures, with a contract test kit (test-jar)
testrunner-workbench/                   the workbench's services: servers, IGs, suites, explore, author, validate, generate – no Spring, no HTTP server
testrunner-workbench-web/               the workbench as an application: REST /api/v1, security, executable jar, Dockerfile (the workbench image)
testrunner-workbench-ui/                the workbench's front end: an npm project (TypeScript, Lit, CodeMirror 6), built by Maven
testrunner-test-support/                test doubles (src/test, test-jar): in-memory FHIR server, fake validator, sample data
testrunner-workbench-e2e/               the workbench in a real browser (Playwright for Java; src/test; the tests run only with -Pe2e, -Dworkbench.e2e=true or WORKBENCH_E2E=true)
testrunner-server-lab/                  playground against HAPI FHIR R4 and R5 with the AT Core profiles (src/test, docker-compose.yml)
config/                                 development configurations
docker-compose.yml                      the runner in a container next to HAPI FHIR
workbench-demo/                         the workbench demo: docker-compose.yml (HAPI R4/R5 with AT Core + the workbench, nothing but Docker), the demo image, demo.sh for a build
action.yml                              the GitHub Action that runs the published image
ci/                                     GitLab CI template, smoke tests of the images (runner, workbench, demo)
LICENSE                                 Mozilla Public License 2.0
testdata/                               TestScripts, Example Instances, profiles from the PoC (r4, r5, samples)
docs/                                   architecture, decisions, configuration, logging, validation, FHIR versions
CLAUDE.md                               the rules for every change, for coding agents and people
.claude/skills/                         condensed project knowledge for coding agents (Claude Code skills)
```

## Documentation

* [Wiki](docs/wiki/README.md) – guided tour: modules, how a run works, design insights, extending, troubleshooting
* [Architecture](docs/architecture.md) – modules, runtime, execution semantics, differences to the PoC, open points
* [FHIR versions](docs/fhir-versions.md) – how R4/R5 are mapped without duplication, and how to add R6
* [Configuration](docs/configuration.md) – all properties, PoC mapping, library use, extending the Spring configuration
* [Logging](docs/logging.md) – run log, request ids, communication log
* [Validation](docs/validation.md) – validator setup, process, server and attach mode, silent-pass protection, the negative control
* [Workbench modules](docs/wiki/modules/README.md) – services, generator API, web (REST, security) and front end of the workbench
* [Decisions (ADRs)](docs/adr/README.md)
* [Changes](CHANGELOG.md) – what changes results of existing TestScripts or the API

Condensed versions for coding agents live in [`.claude/skills/`](.claude/skills) (Claude Code project skills,
start with `testrunner-overview`). They summarize the documents above; when a behaviour changes, update the
document, the ADR and the matching skill together.

## License

Copyright © 2026 Michael Ratzenböck. [Mozilla Public License 2.0](LICENSE): a file of this project you change stays
under the MPL, and you must make the source of that file available to the recipients of what you distribute; you may
combine it with code under other licenses in a larger work. The libraries the executable jar ships keep their own
licenses: `THIRD-PARTY-NOTICES.txt` lists them (in the executable jar's `META-INF/`, in the container images' `/licenses`,
written by `mvn package` to `testrunner-app/target/classes/META-INF/`), and so does the software bill of materials
(`testrunner-app/target/bom.json`; the workbench's: `testrunner-workbench-web/target/bom.json` for its Java libraries and
`bom-npm.json` in the front end's jar for its JavaScript libraries). `LICENSE` is in every jar and every image. The license notice of the MPL (its
Exhibit A) is not repeated in every source file: [`LICENSE`](LICENSE) in the root is the place where a recipient looks
for it.
