# The workbench – a tour

[Home](README.md) › The workbench

The workbench is a **local web application** for the FHIR TestScript Runner: look at what a FHIR server answers, configure servers and
implementation guides, write and check TestScripts, validate them with the HL7 validator, and **run** them – watching, cancelling, reading
every request that was sent. This page walks through it with a real stack: **HAPI FHIR R4 and R5 with the HL7 Austria AT Core profiles**
on your machine, and the AT Core TestScripts of this repository. It is also the script of a workshop ([below](#a-workshop-in-75-minutes)).

| You can … | on the page | |
|---|---|---|
| send a request to a server and see the exchange, every byte of it | [Explore](#2-explore--what-does-the-server-answer) | |
| evaluate **FHIRPath, JSONPath, XPath as you type** on the response, and see what an **assertion** would decide | [Explore](#2-explore--what-does-the-server-answer) | |
| manage **servers**, **implementation guides** (AT Core or any other) and **suites**, and say which IGs a suite is validated against | [Servers](#1-servers), [IGs](#3-igs-and-suites), [Suites](#3-igs-and-suites) | |
| **validate** a TestScript or a fixture with the HL7 validator, with the findings on the lines of the text | [Validators](#4-validators), [Author](#5-author--testscripts-fixtures-generate) | |
| **author**: add, edit, check TestScripts and fixtures; know what a run would say **before** it sends anything | [Author](#5-author--testscripts-fixtures-generate) | |
| **generate** a TestScript and its fixture from an exchange, review it as a draft, save it | [Generate](#generate-a-testscript-from-an-exchange) | |
| **run** a selection of suites, watch it live, cancel it, open the result down to the exchange, the report and the configuration the run ran with | [Runs](#6-runs) | |
| **repeat a run from the command line** or a pipeline, with the file the run wrote | [Repeat it](#7-repeat-it-from-the-command-line) | |

Three rules hold throughout ([ADR-0028](../adr/0028-workbench-vision-and-scope.md)): **one engine** – the workbench calls the runner, the
version modules' evaluators and the validator, and reimplements none of them; **files are the truth** – TestScripts, fixtures and run
folders are the runner's own layout, reviewable in git and runnable from the CLI; **nothing silent** – what was not validated says so, a
generated assertion is a suggestion you tick, nothing is written without a step you can see.

## Start it

You need Docker (for HAPI), Java 25, Maven 3.9 and the HL7 validator (`validator_cli.jar` in the repository root, see
[validation](../validation.md)). Then, from the repository root:

```sh
mvn -DskipTests package                      # once: builds the runner and the workbench, with its front end
workbench-demo/demo.sh hapi                  # HAPI FHIR R4 (:8090) and R5 (:8091) with AT Core; ~40 s the first time
workbench-demo/demo.sh workbench             # the workbench (:8100); prints the link to open
```

```text
Open http://127.0.0.1:8100/?token=3f9a…      ← open exactly this link: it carries the access token
```

`workbench-demo/demo.sh check` says what is missing on your machine; `workbench-demo/demo.sh down` stops the HAPI servers and forgets their
data (it is in memory). The first start of a validator takes a few seconds per FHIR version; on a machine that never validated before, the
validator downloads the FHIR core packages once.

**The repository is the workspace.** `.workbench/workbench.yml` is versioned and holds what the demo needs; the TestScripts are the
repository's own `testdata/`:

| | Name | What it is |
|---|---|---|
| server | `hapi-r4` | HAPI FHIR R4 with the AT Core R4 profiles installed, `http://localhost:8090/fhir` ([server lab](server-lab.md)) |
| server | `hapi-r5` | the same for R5, `http://localhost:8091/fhir` |
| suite | `at-core-r4` | `testdata/r4`: **create** and **update** a Patient, and a **negative control** that must fail; runs against `hapi-r4` |
| suite | `at-core-r5` | `testdata/r5`: create and update; runs against `hapi-r5` |
| suite | `workshop-r4` | `workbench-demo/workshop-r4`: empty – what you generate or write goes here |
| IG | `at-core-r4-published`, `at-core-r5-published` | the **published** AT Core 2.0.0 packages (`hl7.at.fhir.core.r4#2.0.0`), to try binding an IG; resolved from the package cache or the registry |

The repository's TestScripts use the AT Core **2.1.0** profile URLs (`https://fhir.hl7.at/core/r4/…`), which each suite's own `Profiles/`
folder defines – that is the IG the validator uses for them. The published 2.0.0 package has other canonical URLs
(`http://hl7.at/fhir/HL7ATCoreProfiles/4.0.1/…`): binding it to a suite is a good way to see [profile coverage](#5-author--testscripts-fixtures-generate)
at work. What the workbench writes while it runs – `runs/`, `.workbench/explore/`, `.workbench/drafts/` – is git-ignored.

*The pictures below were made by a browser that does what the page says, against fresh servers, on a copy of the workspace at a neutral path
(`/tmp/workshop`, which is what the header shows): [how to make them again](#how-the-pictures-are-made).*

## 1. Servers

![The page Servers: two HAPI servers, both answered; the check of the R5 server below](images/workbench/01-servers.png)

A **server profile** is a name, a base URL, headers and an optional OAuth2 client, and the FHIR version. **Check** sends `GET [base]/metadata` and
shows the FHIR version, the software, the resource types and **the profiles the server declares** – set against the IGs of the suites that use
it. Both lab servers answer; HAPI declares 154 profiles – 146 of the base specification and **8 from AT Core**.

* **Credentials are references, never values.** A header such as `Authorization` can only be `${FHIR_TOKEN}` (or `Bearer ${FHIR_TOKEN}`): the
  workbench reads the environment variable when it sends, and nothing secret is written to `workbench.yml`, a log, a report or an answer of the API.
  A plain value is refused, and the message does not repeat it. The lab servers need none.
* A server is where a suite **runs**; whether it enforces a profile is the server's own configuration. The lab servers validate a resource
  that **claims** an AT Core profile (`meta.profile`) when it is written – that is what the next step shows.

## 2. Explore – what does the server answer?

Choose a server, a method and a path **below its base** (a URL elsewhere is refused before anything is sent), add headers and a body, **Send**.
Here: `POST Patient` with `Patient-HL7ATCorePatientCreateTestExample.json`, an AT Core patient.

![Explore: the request, the exchange 201 Created, and the expression Patient.name.family evaluated on the response](images/workbench/02-explore.png)

* **The exchange** is the runner's own: the same HTTP client, the same request ids (`REQ-0003`), the same communication log on disk
  (`.workbench/explore/session_…/communication/`). **Show raw** is the bytes of `request.http` and `response.http`; headers that carry
  credentials are masked.
* **Evaluate** runs a FHIRPath, JSONPath or XPath on the response **as you type**, with the engine of the server's FHIR version – the one an assertion
  would use. An expression that cannot be evaluated is the *answer*, with the reason (`ofType()` is rejected by both HAPI engines, for example, and the
  runner says so instead of finding nothing).
* **Preview an assertion** takes the JSON of a `TestScript.test.action.assert` and says what the runner **would decide** on this exchange, pass,
  fail or error, with its message – before you write a TestScript.
* **Validate** checks the body of the exchange against the base specification or a profile of a suite's IGs, as a run would.

Now the same request with `Patient-HL7ATCorePatientNonConformantTestExample.json` – a patient that claims AT Core and has **two** social security
numbers where the profile allows one:

![Explore: 422 Unprocessable Content; the expression OperationOutcome.issue.first().diagnostics says why](images/workbench/03-explore-refused.png)

HAPI answers **422** with an `OperationOutcome`. Typing `OperationOutcome.issue.first().diagnostics` into *Evaluate* gives the reason, from the server's
own validation: *Patient.identifier:socialSecurityNumber: max allowed = 1, but found 2*. This is what the negative control of the AT Core TestScripts
relies on ([validation](../validation.md)).

## 3. IGs and suites

![The page IGs: the published AT Core R4 2.0.0 package resolved from the cache, its 11 profiles](images/workbench/04-igs.png)

An **IG entry** is a package (`hl7.at.fhir.core.r4#2.0.0`, `#2.1.x`, `#current`, `#dev`) or a folder or file. **Check** resolves it **exactly as a run
would** – the package cache first, else the registry, dependencies, checksum – and lists what it defines. The workbench names no IG of its own: AT
Core is configuration here like any other.

A **suite** is a folder in the runner's layout (`Test_Scripts/`, `Example_Instances/`, `Profiles/`), a FHIR version (`AUTO`, `R4`, `R5`), the server it
runs against and the **IGs it is validated against, in order**. Edit `workshop-r4` and tick the published package:

![The suite form: the IG AT Core R4 2.0.0 ticked, with the order buttons](images/workbench/05-suites-bind.png)

![The page Suites: workshop-r4 is bound to the IG; Resolve IGs says what validating it costs](images/workbench/06-suites.png)

**Resolve IGs** says what a run with these IGs costs *before* it starts – a managed validator for FHIR R4 with one IG, 5–7 s the first time – and what is
wrong with them together (another FHIR version, a canonical URL two IGs define). A suite with a problem does not run.

## 4. Validators

![The page Validators: the managed validator, and its check – valid TestScript valid, invalid TestScript invalid, for R4 and R5](images/workbench/07-validators.png)

The **managed validator** is the `validator_cli.jar` of `--workbench.validation.validator-jar`; the workbench starts it when it is first needed. A validator
that is **already running** can be attached here (loopback only, unless you say otherwise). **Check** is the **negative control**: the validator must
call a valid TestScript valid *and* one without the elements the specification requires invalid, for every FHIR version. A validator that says
*valid* to everything is worse than none – so it is **not ready** until it proves otherwise, and a validation that did not happen is shown as *not
validated*, never as a pass.

## 5. Author – TestScripts, fixtures, generate

Choose a suite on **Author**. The tabs are *TestScripts*, *Fixtures*, *Drafts* and *Generate*.

![TestScripts of at-core-r4: three files, each read and checked as a run would](images/workbench/08-testscripts.png)

The **state** of each file is what a run would do with it before it sends anything: read it, apply the runner's own checks (every problem at once,
each with its place), resolve its fixtures. **Open** shows the editor:

![A TestScript open: the editor with the validator's findings on its lines, the validation, the check, the fixtures it resolves and its profile](images/workbench/09-testscript-edit.png)

* **Check** is live: *No problems: a run would not stop before it sends.* It lists the fixtures the TestScript uses and the file each resolves to, and
  the **profiles** it names with **profile coverage** – defined by the suite's `Profiles/` folder here. A profile no IG of the suite defines is said so
  *before* a run asks the validator.
* **Validate** asks the validator – the real HL7 validator here – and puts the findings on the **lines** of the text. Warnings and information are shown, not hidden.
* **Save** writes the file only if the checks and the validator pass; a name is never a path, a write is atomic, an existing file is replaced only if you
  say so. (*Not validated* is written and shown as such.) A suite outside the workspace is read-only, and every control that writes says why it is off.

**Fixtures** are the Example Instances a TestScript sends. The page lists who uses each, and checks each against the profiles it claims:

![A fixture open: the non-conformant example, marked as meant to be invalid, with the validator's finding](images/workbench/10-fixture.png)

The non-conformant patient is **invalid on purpose**: the author marks it *meant to be invalid* with a reason, and the page then reads the validator's *invalid*
as expected – "invalid – as meant" – while a *valid* answer would be a finding. Deleting a fixture a TestScript uses names the TestScript and needs `force`.

### Generate a TestScript from an exchange

Back in *Explore*, an exchange offers **Generate a TestScript from this exchange**: the request becomes an operation, its body a fixture, and the assertions
you tick check the response – each with the verdict the runner would give on this very exchange.

![Generate from an exchange: suggested assertions with their previewed verdicts; only the status is ticked](images/workbench/11-generate.png)

Only the status is ticked by default. **Start** makes a **draft** – nothing is in the suite yet:

![A draft: the TestScript and the fixture, each checked again, with the options and notes of the generator](images/workbench/12-draft.png)

**Save to suite…** lists the files first. Every artifact is checked again, and if one fails, or one would overwrite a file you did not name, **nothing** is
written; fixtures are written before TestScripts.

![Saved to the suite workshop-r4: the fixture and the TestScript, both new](images/workbench/13-draft-saved.png)

![The TestScripts of workshop-r4: the generated one, state ok](images/workbench/14-workshop-testscripts.png)

The generator is a **contract** ([ADR-0037](../adr/0037-external-generators.md)): this one builds from an exchange; another project's generator – from a
profile, a resource type, a CapabilityStatement – plugs in behind the same draft, the same checks and the same save.

## 6. Runs

**Runs** starts the runner itself: the same `TestRunner`, the same folders, with a configuration built from the profiles of the workspace. A run is the
folder `<workspace>/runs/run_<time>/`, so everything the command line makes shows up in the history too.

Choose suites, a server (or each suite's own), *run* or *check* (a check loads and checks the TestScripts and **sends nothing**), a selection and limits.
The selection is the CLI's: globs on the file name, the `TestScript.name` or its url, and on test names. The negative control is in the suite on
purpose, so this run leaves it out **by name** – `*Create, *Update` – and **Preview** says what it would do first:

![The run form with its preview: nothing keeps it from starting, four TestScripts in the order of the run, the configuration it would write](images/workbench/15-run-preview.png)

* The preview lists **what keeps a run from starting** – an IG that cannot be resolved, a suite with no server, an environment variable a server profile refers to
  that is not set – in words, before anything starts. A value for a missing variable can be typed **for this run only**: kept in memory, sent with the request,
  never written anywhere.
* It shows the **configuration it would write**. Credentials stay `${NAME}`; IGs are `name#version` with the version actually found.

**Start**, and watch:

![A run in progress: counters, the activity feed, the TestScripts waiting and running, Cancel](images/workbench/16-run-live.png)

Progress arrives as **server-sent events** (each carries the counters; a reconnecting browser gets what it missed). **Cancel** stops the run *between
actions* – nothing is killed: the running request finishes, the teardown runs, the reports are written, the state is `stopped`. One run at a time.

The result: TestScripts → phases → actions, each with its outcome (*pass*, *fail*, *error*, *skip*):

![The result of the run: four TestScripts passed; the phases and actions of the first](images/workbench/17-run-result.png)

Every action that sent a request has a **request id**. Click it, and the **exchange** opens – the bytes the communication log wrote, as text:

![The exchange REQ-0002: the POST of the patient and HAPI's 201 Created](images/workbench/18-run-exchange.png)

The run's folder has more, and the page opens it: the **report** (`report.html`, in a frame that allows no script and may be framed by this application only),

![The HTML report of the run, in its sandboxed frame](images/workbench/19-run-report.png)

the **configuration the run ran with** (`effective-config.yml`) and `testrunner.log`:

![effective-config.yml: the suites with their servers, as a command line would read them](images/workbench/20-run-config.png)

![The history: the runs of the workspace, whoever made them](images/workbench/21-run-history.png)

### The negative control – red on purpose

Select `*Negative*` and run it. A run that passes would mean **validation did not run**; this one must fail:

![The negative control: both assertions failed – HAPI answered 422, and the validator rejects the answer](images/workbench/22-run-negative-control.png)

HAPI refuses the patient (422), so `responseCode in 200,201` fails; the validator's verdict on the `OperationOutcome` fails `validateProfileId`. The
request ids in the messages are buttons, too. If this run ever turns green, something stopped checking.

## 7. Repeat it from the command line

Every run wrote `runs/run_<time>/effective-config.yml`. It is the `testrunner.*` configuration the run ran with, so the command line, a pipeline and a
colleague without the workbench repeat it:

```sh
java -jar testrunner-app/target/testrunner-app-0.1.0-SNAPSHOT-exec.jar --config=runs/run_2026-12-24_00-00-03-903/effective-config.yml
#  … Summary run_…: 4 TestScript(s), 4 passed, 0 failed, 0 errors, 0 skipped -> PASS      exit code 0
```

```yaml
testrunner:
  suites:
    - name: "at-core-r4"
      base-dir: "/path/to/FHIR-TestRunner/testdata/r4"
      fhir-version: "R4"
      fhir-server:
        base-url: "http://localhost:8090/fhir"
    - name: "at-core-r5"
      base-dir: "/path/to/FHIR-TestRunner/testdata/r5"
      fhir-version: "R5"
      fhir-server:
        base-url: "http://localhost:8091/fhir"
  execution: {parallelism: 2, …}
  validation: {enabled: true, mode: "server", validator-jar: "…/validator_cli.jar", …}
  select:
    test-scripts: ["*Create", "*Update"]
```

Credentials in that file are still `${NAME}`: give the same environment variables. For the same suites without the workbench there are ready configurations for the
lab servers: [`config/lab.yml`](../../config/lab.yml) (R4 and R5, create and update – **passes**) and
[`config/lab-negative-control.yml`](../../config/lab-negative-control.yml) (**must fail**):

```sh
java -jar testrunner-app/target/testrunner-app-0.1.0-SNAPSHOT-exec.jar --config=config/lab.yml                    # exit code 0
java -jar testrunner-app/target/testrunner-app-0.1.0-SNAPSHOT-exec.jar --config=config/lab-negative-control.yml   # exit code 1, as it should
```

## A workshop in 75 minutes

**Before** (each participant, 20 minutes, with a network): the checklist of [Start it](#start-it) – `demo.sh check` is green, the link opens the page, *Servers › Check* answers
for both servers. Do this the day before: the HAPI image is about 500 MB, the first validator start downloads packages.

| Min | Show | Say / do | Look for |
|---|---|---|---|
| 5 | the pictures at the top of this page | one engine, files are the truth, nothing silent; the workbench is a front end to the runner you know | |
| 10 | **Servers**, **Explore** | check both servers; POST the AT Core patient, then the non-conformant one; type `OperationOutcome.issue.first().diagnostics` | the server's own 422 reason, found by typing |
| 5 | **Explore** → *Preview an assertion* | on the POST (201): `{"responseCode":"201"}` passes, `{"responseCode":"200"}` fails with *Expected '200', got '201'* | the runner's verdict **before** a TestScript exists |
| 5 | **IGs**, **Suites** | check the published AT Core 2.0.0; bind it to `workshop-r4`; *Resolve IGs* | what a run costs is said first; the canonical URLs differ from the repository's 2.1.0 |
| 5 | **Validators** | check the managed validator | the negative control: *valid* and *invalid* both proven |
| 15 | **Author** | open the create TestScript, *Validate*; open the non-conformant fixture and mark it *meant to be invalid* | findings on lines; "invalid – as meant" |
| 10 | **Generate** | from the POST in *Explore*: tick two more assertions, *Start*, read the draft, *Save to suite…* | nothing is in the suite until the list of files is confirmed |
| 15 | **Runs** | run `at-core-r4` and `at-core-r5` with `*Create, *Update`; open an exchange; the report; the configuration; then `*Negative*` | live events; the 422 behind a red run |
| 5 | a terminal | repeat the run with `effective-config.yml`; `--config=config/lab.yml` | exit code 0; the same result without a browser |

**Things to try** (for the participants): choose the server `hapi-r5` for the suite `at-core-r4` and read the warning of the preview (the server is FHIR R5, the suite R4); run in mode *check* and see that nothing is
sent (`docker compose -f testrunner-server-lab/docker-compose.yml logs -f hapi` stays quiet); set *Fail fast* and a time limit of 1 second; edit a TestScript so that an assertion is wrong and read the message in the result; give a server profile the header
`Authorization: Bearer ${NOT_SET}` and see the preview refuse to start; start a run and press *Cancel*.

**Reset between two sessions:**

```sh
workbench-demo/demo.sh down && workbench-demo/demo.sh hapi                  # new HAPI servers
git checkout .workbench/workbench.yml                                      # the IG binding and fixture marks
git clean -fdx runs .workbench/explore .workbench/drafts workbench-demo/workshop-r4   # what the workbench wrote
```

## When something does not work

| You see | Because | Do |
|---|---|---|
| `wrong java: version 17 …` | the first `java` on the PATH is older than 25 | put a JDK 25 first on the PATH (`JAVA_HOME`) |
| *Check* of a server: `unreachable` | HAPI is not up (yet) | `workbench-demo/demo.sh hapi`; the first start takes ~40 s |
| the page says *Unauthorized* | the link without `?token=`, or an old token | open the link printed at start; each start has a new one (`WORKBENCH_TOKEN=… demo.sh workbench` fixes it) |
| port 8100 is in use | another workbench | `WORKBENCH_PORT=8101 workbench-demo/demo.sh workbench` |
| *Validators* is empty, runs say *not validated* | no validator is configured | `validator_cli.jar` in the repository root, or `VALIDATOR_JAR=…`; see [validation](../validation.md) |
| the first validation takes a minute | the validator downloads the FHIR packages once | wait; it is in `~/.fhir/packages` afterwards |
| the preview says *environment variable … is not set* | a server profile refers to `${NAME}` | export it before you start the workbench, or type it for this run |
| a run ends `error` with "Did not end" | it was stopped while a request ran | see the run's `testrunner.log`; [run lifecycle](run-lifecycle.md) |
| `422` from HAPI on your own resource | it claims an AT Core profile it does not meet – that is the feature | read `OperationOutcome.issue.diagnostics` in *Evaluate* |

## How the pictures are made

`workbench-demo/screenshots.sh` resets the HAPI servers, copies the workspace to `/tmp/workshop`, starts the workbench and runs `WorkbenchDocsIT`
([module testrunner-workbench-e2e](modules/testrunner-workbench-e2e.md)) – a Playwright test that does what this page says, step by step, and fails if a step no longer works. It
takes about three minutes and rewrites `docs/wiki/images/workbench/`. So the tour and the product cannot drift apart unnoticed: change a screen, run the script, look at
the diff of the pictures.

## What it does not do yet

The workbench is built in phases ([ADR-0028](../adr/0028-workbench-vision-and-scope.md)); explore, configure, author and run are in. **Not yet:** a structured editor for operations and
assertions, generation from a CapabilityStatement or a profile, the mapping of several servers to one TestScript, several runs at a time, remembering the last selection, and paging of the history. The
update of the ADR lists them with the reasons. One generator is built in; the contract for others is there and no external adapter exists.

## See also

[Modules: workbench](modules/testrunner-workbench.md), [web](modules/testrunner-workbench-web.md) (the API and the security rules), [ui](modules/testrunner-workbench-ui.md) ·
[Server lab](server-lab.md) (the HAPI servers) · [Validation](../validation.md) · [How a run works](run-lifecycle.md) · [Samples](samples.md) ·
ADRs [0028](../adr/0028-workbench-vision-and-scope.md) to [0039](../adr/0039-browser-tests-of-the-workbench.md).
