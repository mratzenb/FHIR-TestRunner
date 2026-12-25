# The workbench – a tour

[Home](README.md) › The workbench

The workbench is a **local web application** for the FHIR TestScript Runner: look at what a FHIR server answers, configure servers and
implementation guides, write and check TestScripts, validate them with the HL7 validator, and **run** them – watching, cancelling, reading
every request that was sent. This page walks through it with a real stack: **HAPI FHIR R4 and R5 with the HL7 Austria AT Core profiles**
on your machine, and the AT Core TestScripts of this repository. New to testing? Read [Testing a FHIR server](fhir-testing.md) first: the idea on
one page, and an exercise in the workbench. This page is also the script of a workshop ([below](#a-workshop-in-90-minutes)).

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

## Quick start with Docker

You need **Docker** and one file – no Java, Maven, Node, clone or validator download. The Docker VM needs about 6 GB to itself (two HAPI servers about 2.5 GB, the
workbench with its validators about 2 GB; Docker Desktop and Rancher Desktop default to less) and the internet to pull the images. The file
[`workbench-demo/docker-compose.yml`](../../workbench-demo/docker-compose.yml) starts **HAPI FHIR R4 and R5 with the AT Core profiles** and **the workbench with the HL7 validator**
on a workspace of the AT Core TestScripts of this repository:

```sh
curl -O https://raw.githubusercontent.com/mratzenb/FHIR-TestRunner/main/workbench-demo/docker-compose.yml     # or, in a clone: cd workbench-demo
docker compose up                                                              # ~1-2 minutes the first time; the link is in the log
```

```text
workbench-1  | … The workbench is running. Open http://127.0.0.1:8100/?token=3f9a…
```

Open exactly that link: it carries the access token, which is new at every start (`WORKBENCH_TOKEN=… docker compose up` fixes it, for a bookmark). Then the tour below works as shown:
the servers `hapi-r4` and `hapi-r5`, the suites `first-failure`, `at-core-r4`, `at-core-r5` and `workshop-r4`, the validator. `docker compose down -v` stops everything and forgets it all; without
`-v` the workspace – what you generate or edit – stays in its volume for the next start.

* **The port is on the loopback of your machine only** (`127.0.0.1:8100`; `WORKBENCH_PORT=8101` changes it). The workbench speaks plain HTTP and the token is in the link: never publish it as `-p 8100:8100`, which
  would open it to the network. Reaching it by another name (a proxy, `host.docker.internal`) needs `WORKBENCH_ALLOWED_HOSTS=name1,name2`; a TLS proxy in front is the answer for anything beyond one machine
  ([ADR-0040](../adr/0040-workbench-container-image.md), [ADR-0031](../adr/0031-workbench-security.md)).
* **`localhost` in a container is the container.** The workspace of the demo names the servers by their service names in the compose network, `http://hapi:8080/fhir` and `http://hapi-r5:8080/fhir`; the repository's own
  `.workbench/workbench.yml` (a run on the host, [below](#build-it)) says `http://localhost:8090/fhir`. The servers are not published; to use them from a browser add `ports: ["8090:8080"]` to `hapi`.
* **Once the images are pulled, the demo needs no internet** (`docker compose pull` gets them without starting anything). The demo image holds the FHIR packages of the validator for R4 and R5 and the published AT Core packages.
  With the internet the validator looks for newer versions of the terminology and extensions packages and may download them; without it, it takes the ones in the image. A package you add yourself is downloaded when it is first used.

The image alone, for **your own project folder** – a workspace is any folder, and an empty one works (the lists are empty, the first entry you save creates `.workbench/workbench.yml`):

```sh
docker run --rm -p 127.0.0.1:8100:8100 -v "$PWD:/workspace" --user "$(id -u):$(id -g)" \
    -v fhir-packages:/home/runner/.fhir/packages ghcr.io/mratzenb/fhir-testrunner-workbench:latest-validator
```

`…-workbench:X.Y.Z` is the same without a validator (bring one with `-v …/validator_cli.jar:/opt/validator/validator_cli.jar -e VALIDATOR_JAR=/opt/validator/validator_cli.jar`; without one, every validation says
*not validated*, never *valid*). A server on your machine is `http://host.docker.internal:8080/fhir` from inside the container. Docker on macOS does not keep the owner of files a container user creates in
a bind mount; use a volume (`-v my-workspace:/workspace`) there, or accept that the owner is another one. The tags are those of the runner's images ([ADR-0020](../adr/0020-published-images.md)); how the images are built
and tested is in [Build and test › Workbench image](build-and-test.md#workbench-image).

## Build it

For developers of the workbench, or for the jar from the working tree: you need Docker (for HAPI), Java 25, Maven 3.9 and the HL7 validator (`validator_cli.jar` in the repository root, see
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
| suite | `first-failure` | `workbench-demo/first-failure`: the exercise of [Testing a FHIR server](fhir-testing.md#your-first-failure), with two mistakes on purpose; runs against `hapi-r4` |
| suite | `at-core-r4` | `testdata/r4`: **create** and **update** a Patient, and a **negative control** that must fail; runs against `hapi-r4` |
| suite | `at-core-r5` | `testdata/r5`: create and update; runs against `hapi-r5` |
| suite | `workshop-r4` | `workbench-demo/workshop-r4`: empty – what you generate or write goes here |
| IG | `at-core-r4-published`, `at-core-r5-published` | the **published** AT Core 2.0.0 packages (`hl7.at.fhir.core.r4#2.0.0`), to try binding an IG; resolved from the package cache or the registry |
| IG | `at-core-r4-testdata` | the folder `testdata/r4/Profiles`, the profiles `hapi-r4` has installed; `first-failure` is validated against it |

The repository's TestScripts use the AT Core **2.1.0** profile URLs (`https://fhir.hl7.at/core/r4/…`), which each suite's own `Profiles/`
folder defines – that is the IG the validator uses for them. The published 2.0.0 package has other canonical URLs
(`http://hl7.at/fhir/HL7ATCoreProfiles/4.0.1/…`): binding it to a suite is a good way to see [profile coverage](#5-author--testscripts-fixtures-generate)
at work. What the workbench writes while it runs – `runs/`, `.workbench/explore/`, `.workbench/drafts/` – is git-ignored.

*The pictures below were made by a browser that does what the page says, against fresh servers, on a copy of the workspace at a neutral path
(`/tmp/workshop`, which is what the header shows): [how to make them again](#how-the-pictures-are-made).*

## 1. Servers

![The page Servers: two HAPI servers, both answered; the check of the R4 server below](images/workbench/01-servers.png)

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

**Servers by destination.** A TestScript can address several servers (`TestScript.destination`, [ADR-0019](../adr/0019-several-servers.md)): the list of TestScripts says "2 servers: destinations 1, 2".
The suite form then has the section *Servers by destination*: one select for each destination that its TestScripts name (and *Another destination* for one they do not), each choosing a server of the
workspace. A TestScript with one destination goes to the server mapped to it, else to the server of the suite or the run; one with several destinations needs **every** one mapped – there is no fallback. The preview
lists the destinations of the suite, warns about one nobody maps (the TestScripts that need it will not run) and about a server chosen for the whole run, which does not replace the mapping. The mapping is in
`effective-config.yml` (`fhir-servers`, the keys quoted), so the command line repeats the run. A server that a suite maps cannot be deleted.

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
* **Operations and assertions** is the second view of the editor, next to *Text*. Each action of the Setup, the tests and the Teardown is a form – the type of an operation and what it takes, the check of an
  assertion with its operator and value – drawn from what the runner supports for the file's FHIR version (R4 and R5 differ, e.g. in the response codes). A change is made in the text and checked as typing is;
  you can add, remove and move actions and tests, and an assertion that the runner does not support says so. What the forms do not show (the metadata, `publisher`, anything the runner ignores) stays in the file as it was.
  A TestScript in XML is edited as text, and the view says so.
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

### Generate TestScripts from a CapabilityStatement

The second generator, *capability*, takes a **CapabilityStatement**: paste its JSON, or give the id of an exchange of *Explore* whose response is one (`GET [base]/metadata`) – it never fetches an address on its own.
It writes one TestScript for each resource type the statement declares and one for the server: **read, vread, update, history, search and create-and-delete**, each only for an interaction the statement declares,
with the **Example Instances of the suite** as fixtures (`Patient-pat-1.json` for a Patient; the options `resourceTypes` and `writes` narrow it). What it did not write – a type for which the suite has no Example Instance, a
statement without a delete, search parameters, operations and patch, which need values only you know – is in the notes of the draft, which is saved like any other.

The generator is a **contract** ([ADR-0037](../adr/0037-external-generators.md)): these two are built in; another project's generator – from a
profile, a resource type – plugs in behind the same draft, the same checks and the same save.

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

![An exchange: the POST of the patient and HAPI's 201 Created](images/workbench/18-run-exchange.png)

If a fixture could not be created or deleted, the message of the *setup* or *teardown* has the same button, and **open fixture** leads to its file in
*Author*: read what the server said, correct the fixture, run again.

The run's folder has more, and the page opens it: the **report** (`report.html`, in a frame that allows no script and may be framed by this application only),

![The HTML report of the run, in its sandboxed frame](images/workbench/19-run-report.png)

the **configuration the run ran with** (`effective-config.yml`) and `testrunner.log`:

![effective-config.yml: the suites with their servers, as a command line would read them](images/workbench/20-run-config.png)

![The history: the runs of the workspace, whoever made them](images/workbench/21-run-history.png)

### The negative control – red on purpose

Select `*Negative*` and run it. A run that passes would mean **validation did not run**; this one must fail:

![The negative control: both assertions failed – HAPI answered 422, and the validator rejects the answer](images/workbench/22-run-negative-control.png)

HAPI refuses the patient (422), so `responseCode in 200,201` fails; the validator's verdict on the `OperationOutcome` fails `validateProfileId`. Each
assertion says why, next to the request it checked. If this run ever turns green, something stopped checking.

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

## A workshop in 90 minutes

**Before** (each participant, 20 minutes, with a network): the checklist of [Quick start with Docker](#quick-start-with-docker) – `docker compose up` shows the link, the link opens the page, *Servers › Check* answers
for both servers (with the build of [Build it](#build-it): `demo.sh check` is green). Do this the day before: the images are about 1.4 GB together. In the room nothing is downloaded any more
(with the build of *Build it* the first validation of each FHIR version downloads packages: run the AT Core suites once).

| Min | Show | Say / do | Look for |
|---|---|---|---|
| 5 | [Testing a FHIR server](fhir-testing.md) | why test, the parts of the TestScript, the difference between `fail` and `error` | a test is about the server, a validation about a resource |
| 15 | [Your first failure](fhir-testing.md#your-first-failure) | everybody runs `first-failure` and corrects it: first the fixture, then the assertion | *error* → *fail* → *pass*; "who is right?" answered with the server's reason and the specification |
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
docker compose down -v && docker compose up                                 # Docker: new servers, a fresh workspace from the image
```

```sh
workbench-demo/demo.sh down && workbench-demo/demo.sh hapi                  # a build: new HAPI servers
git checkout .workbench/workbench.yml workbench-demo/first-failure         # the IG binding, the fixture marks, the exercise
git clean -fdx runs .workbench/explore .workbench/drafts workbench-demo/workshop-r4   # what the workbench wrote
```

## When something does not work

| You see | Because | Do |
|---|---|---|
| `wrong java: version 17 …` | the first `java` on the PATH is older than 25 | put a JDK 25 first on the PATH (`JAVA_HOME`) |
| *Check* of a server: `unreachable` | HAPI is not up (yet) | `workbench-demo/demo.sh hapi`; the first start takes ~40 s. In a container: the address must be a service name of the compose file (`http://hapi:8080/fhir`), not `localhost` |
| the page says *Unauthorized* | the link without `?token=`, or an old token | open the link printed at start (`docker compose logs workbench`); each start has a new one (`WORKBENCH_TOKEN=… docker compose up` or `… demo.sh workbench` fixes it) |
| port 8100 is in use | another workbench | `WORKBENCH_PORT=8101 docker compose up` or `WORKBENCH_PORT=8101 workbench-demo/demo.sh workbench` |
| `docker compose up`: a server container disappears, runs end `error` with `UnresolvedAddressException` or `ConnectException`, everything gets slow | the Docker VM is out of memory and the kernel stopped a HAPI server | give Docker 6 GB for the demo alone, 8 GB if other containers run (*Settings › Resources*); `docker compose ps -a` shows what exited |
| the browser says *Forbidden* at an address other than `127.0.0.1` or `localhost` | `Host` and `Origin` are checked (DNS rebinding) | open the link as printed; for another name `WORKBENCH_ALLOWED_HOSTS=name` |
| *Validators* is empty, runs say *not validated* | no validator is configured | `validator_cli.jar` in the repository root, or `VALIDATOR_JAR=…`; see [validation](../validation.md) |
| the first validation takes a minute | the validator loads the FHIR packages, and downloads them once if they are not in `~/.fhir/packages` (the demo image has them) | wait; the next validation with the same IGs is fast |
| the preview says *environment variable … is not set* | a server profile refers to `${NAME}` | export it before you start the workbench, or type it for this run |
| a run ends `error` with "Did not end" | it was stopped while a request ran | see the run's `testrunner.log`; [run lifecycle](run-lifecycle.md) |
| `422` from HAPI on your own resource | it claims an AT Core profile it does not meet – that is the feature | read `OperationOutcome.issue.diagnostics` in *Evaluate* |

## How the pictures are made

`workbench-demo/screenshots.sh` resets the HAPI servers, copies the workspace to `/tmp/workshop`, starts the workbench and runs `WorkbenchDocsIT`
([module testrunner-workbench-e2e](modules/testrunner-workbench-e2e.md)) – a Playwright test that does what this page says, step by step, and fails if a step no longer works. It
takes about three minutes and rewrites `docs/wiki/images/workbench/`. So the tour and the product cannot drift apart unnoticed: change a screen, run the script, look at
the diff of the pictures.

## What it does not do yet

The workbench is built in phases ([ADR-0028](../adr/0028-workbench-vision-and-scope.md)); explore, configure, author (with the structured editor and generation from an exchange or a CapabilityStatement), the mapping of several servers and run are in. **Not yet:**
structured editing of a TestScript in XML, generation from a profile, several runs at a time, remembering the last selection, and paging of the history. The updates of the ADR list them with the reasons. Two generators
are built in; the contract for others is there and no external adapter exists.

## See also

[Modules: workbench](modules/testrunner-workbench.md), [web](modules/testrunner-workbench-web.md) (the API and the security rules), [ui](modules/testrunner-workbench-ui.md) ·
[Server lab](server-lab.md) (the HAPI servers) · [Validation](../validation.md) · [How a run works](run-lifecycle.md) · [Samples](samples.md) ·
ADRs [0028](../adr/0028-workbench-vision-and-scope.md) to [0040](../adr/0040-workbench-container-image.md).
