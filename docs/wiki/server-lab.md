# Server lab

[Home](README.md) › Server lab

A place to **play with expressions and paths on the responses of a real FHIR server**: a HAPI FHIR server for **R4** and one
for **R5**, each with the HL7 AT Core profiles of its version installed, the runner's own FHIRPath, JSONPath and XPath on
what they answer, and every exchange between the runner and a server one click away. It is the Maven module
`testrunner-server-lab` ([ADR-0027](../adr/0027-server-lab-module.md)); nothing depends on it. The experiments are written
once and run on both versions, which is also how the differences between R4 and R5 show up ([what they found](#what-the-experiments-found)).

```mermaid
flowchart LR
    exp["an experiment<br/>LabScript · Probe<br/>(no version of its own)"] --> runner["TestRunner<br/>(the real one)"]
    runner -- "R4 TestScript · HTTP" --> hapi4[("HAPI FHIR R4<br/>+ AT Core profiles<br/>localhost:8090")]
    runner -- "R5 TestScript · HTTP" --> hapi5[("HAPI FHIR R5<br/>+ AT Core profiles<br/>localhost:8091")]
    runner --> out["target/lab-results/r4 · r5/<br/>report · communication/ · wire.log"]
    compose["docker-compose.yml"] -. starts .-> hapi4
    compose -. starts .-> hapi5
    prof4["testdata/r4/Profiles"] -. installed by HAPI .-> hapi4
    prof5["testdata/r5/Profiles"] -. installed by HAPI .-> hapi5
```

The same two servers are what the **workbench demo** runs against: [the workbench – a tour](workbench.md) (`workbench-demo/demo.sh hapi` starts them; a command line
configuration for them is [`config/lab.yml`](../../config/lab.yml)).

## Quick start (IntelliJ IDEA)

1. **Reload the Maven project** once (Maven tool window › Reload All Maven Projects) so the new module is known. The
   run configurations are in `.run/` and appear under the folder *Lab*.
2. **Lab: HAPI up** starts both servers (R4 on port 8090, R5 on 8091; ~30 s the first time, side by side; the image
   `hapiproject/hapi:v8.12.0-1` is the one `HapiServerIT` uses). You can skip this: the tests start the server of the
   version they run on when it is not running.
3. **Lab: playground** runs `PlaygroundIT`, once per version: change an expression, run again, read the console – the
   output of R4 and of R5 one after the other, each starting with `[lab] probe on R5: …`. Or run one method from the gutter.
4. **Lab: all experiments** runs every test of the module on both versions (the pinned experiments, ~10 s with the
   servers up).
5. **Lab: HAPI down** removes the servers and their data, **Lab: HAPI reset** does down and up (needed after a change
   of `testdata/r4/Profiles` or `testdata/r5/Profiles`, which HAPI reads only when it starts). Edit a configuration's
   program parameters to name versions: `up R5`, `down R4`, `reset R5`; `status` prints what answers.

Only one version? `-Dlab.versions=R4` (or `R5`) – in the VM options of a run configuration, or on the Maven command line.
The other version is then neither run nor started.

Without the IDE: `docker compose -f testrunner-server-lab/docker-compose.yml up -d hapi hapi-r5` (`hapi` is R4, `hapi-r5`
is R5), then

```sh
mvn -B -pl testrunner-server-lab -am verify -Dtest=NoSuchTest -Dsurefire.failIfNoSpecifiedTests=false -Dfailsafe.failIfNoSpecifiedTests=false
# one test: add  -Dit.test='PlaygroundIT#fhirPathOnAResource'  (and keep the two flags above)
# one version: add  -Dlab.versions=R5
```

A `mvn verify` of the whole project runs the lab tests too, when it can reach or start the servers; without Docker they
are skipped with the reason and the build stays green. A build that had to start a server stops it again afterwards – only
the one it started: an R4 server that was already running stays.

## The servers

`testrunner-server-lab/docker-compose.yml` – a HAPI FHIR JPA server per FHIR version, data in memory:

| | R4 | R5 |
|---|---|---|
| service (and its packer) | `hapi` (`at-core-package`) | `hapi-r5` (`at-core-package-r5`) |
| base URL | `http://localhost:8090/fhir` (`LAB_HAPI_PORT` changes the port) | `http://localhost:8091/fhir` (`LAB_HAPI_R5_PORT`) |
| `hapi.fhir.fhir_version` | `R4` | `R5` |
| AT Core profiles | `testdata/r4/Profiles`, canonical `https://fhir.hl7.at/core/r4/…`; 15 of the 16 are installed | `testdata/r5/Profiles`, canonical `https://fhir.hl7.at/core/r5/…`; 16 of the 17 are installed |
| Example Instances of the experiments | `testdata/r4/Example_Instances` | `testdata/r5/Example_Instances` |

Both are configured alike (the settings are shared in the compose file, `x-hapi-settings`):

| What | How | Why |
|---|---|---|
| AT Core profiles | the StructureDefinitions of the folder are packed into an IG package by the one-shot service `at-core-package` (`-r5`) and installed by HAPI at start (`hapi.fhir.implementationguides`), [see below](#how-the-at-core-profiles-get-into-hapi-the-at-core-package-service) | one source for the profiles; the canonical URLs are those of the TestScripts. A REST `PUT` of the extension profiles is refused by the request validation below, the installer is not |
| Validation on write | `hapi.fhir.validation.requests_enabled` | a resource that **claims** a profile (`meta.profile`) is validated against it: `422` + OperationOutcome if it does not conform |
| No profile claimed | accepted as it is | the server does not make `Patient` require AT Core (`AtCoreProfilesIT.aResourceThatClaimsNoProfileIsAcceptedWhatItContains`) |
| Search cache off | `reuse_cached_search_results_millis: -1` | HAPI otherwise answers an identical search from its cache for a minute (response header `x-cache: HIT`), with the resources of the first one |
| Lenient integrity | the same three settings as `HapiServerIT` | fixtures reference resources that are not on the server |

Terminology is not on the server: value sets such as `https://termgit.elga.gv.at/…` are *not found*, which are
warnings in the OperationOutcome, not errors.

The first request to a fresh server is slow – HAPI builds its CapabilityStatement then (2 MB for R4, 4 MB for R5); it took up
to a minute with both servers starting on 2 CPUs. The lab waits for it (up to 3 minutes) before it says *ready*, so
the experiments run on a warm server.

To use **another server**, name it with `-Dlab.fhir-base-url=<base url>` (R4) or `-Dlab.r5.fhir-base-url=<base url>` (R5);
it must speak that FHIR version and know the AT Core Patient profile of it, else the tests of that version are skipped
saying so (`… speaks FHIR 4.0.1, the lab needs R5`).

## How the AT Core profiles get into HAPI: the `at-core-package` service

The compose file has two pairs of services. `hapi` is the R4 server, `hapi-r5` the R5 server. `at-core-package` and
`at-core-package-r5` are **helpers that run for about a second**, build one file and exit: an IG package (`at-core.tgz`) made
from the loose JSON files of `testdata/r4/Profiles` or `testdata/r5/Profiles`. HAPI installs that package when it starts. The
two pairs differ in the folder they mount, the three values of their manifest, their volume (`package`, `package-r5`) and the
port; the text below is about R4, read `r5` for the other.

**Why a helper at all.** HAPI's starter loads an implementation guide only from a *package* (an npm-style `.tgz` with a
`package/package.json` and the resources below `package/`), by name and version from a registry, or from a `packageUrl`. The
profiles of this repository are loose files, and HAPI's image is distroless: no shell, no `tar`. So a tiny image that has them
(`curlimages/curl`, the one the root `docker-compose.yml` already uses) packs the files, and a volume hands the result over.

```mermaid
sequenceDiagram
    participant C as docker compose up -d hapi
    participant P as at-core-package<br/>(curlimages/curl, root)
    participant V as volume "package"
    participant H as hapi<br/>(HAPI v8.12.0-1, uid 65532)
    C->>P: start it first (hapi depends on it)
    P->>P: copy /profiles/*.json, write package.json
    P->>V: tar czf /out/at-core.tgz
    P-->>C: exit 0
    C->>H: start (condition: service_completed_successfully)
    H->>V: read file:///lab-package/at-core.tgz
    H->>H: install the StructureDefinitions into its database
    H-->>C: /fhir/metadata answers, the profiles are there
```

**Step by step**, with the lines of `testrunner-server-lab/docker-compose.yml`:

| Step | What happens | Why it is written that way |
|---|---|---|
| `depends_on: at-core-package: condition: service_completed_successfully` | Compose starts the packer, waits until it has **exited with 0**, and only then starts `hapi`. If the packer fails, `hapi` does not start and the error is in the `docker compose up` output. | `hapi` must never start without its package: it would run without the profiles and every AT Core test would fail in a confusing way |
| `volumes: ../testdata/r4/Profiles:/profiles:ro` | The repository's folder, relative to the compose file, is mounted into the packer **read-only** (`r5`: the packer of R5). | the profiles stay the one source; the packer cannot change them |
| `volumes: package:/out` | A **named volume** is mounted where the packer writes (`package-r5` for R5). | the way to hand a file from one container to the next; it is removed by `down -v` |
| `user: "0"` | The packer runs as root. | a new named volume is owned by root; the image's own user could not write to it |
| `entrypoint: ["sh", "-ec"]` and the `command` script | `sh -e` runs the script and stops at the first failing command, so a failed `cp` or `tar` is a failed service, not a broken file. In the script `$$` is Compose's way of writing a literal `$`. | the exit code is what `service_completed_successfully` looks at |
| `mktemp -d`, `mkdir package`, `cp /profiles/*.json package/` | A work folder gets a `package/` folder with a copy of every `*.json` of the profiles. | a package keeps its resources in a folder named `package` |
| `environment` of the packer and `printf … > package/package.json` | The manifest is written from three variables: `PACKAGE_NAME` `at.lab.core.r4`, `FHIR_VERSION` `4.0.1`, `CANONICAL` `https://fhir.hl7.at/core/r4` (R5: `at.lab.core.r5`, `5.0.0`, `https://fhir.hl7.at/core/r5`); fixed are `version` `0.0.1`, `type` `fhir.ig` and `dependencies` `{}`. The R5 packer is the R4 one (`<<: *at-core-package`) with these variables and its two volumes replaced. | the name is made up, so the package can never be mistaken for the published `hl7.at.fhir.core.r4`; the empty dependencies mean **nothing is downloaded**; `fhirVersions` names the FHIR version of the StructureDefinitions in it |
| `tar czf /out/at-core.tgz -C "$work" package` and `chmod 644` | The folder is packed into the volume (R4: about 190 KB, 18 entries: the folder, 16 StructureDefinitions, `package.json`; R5: about 200 KB, 19 entries, 17 StructureDefinitions); the file is readable by everyone. | HAPI runs as user 65532 and has to read a file root wrote |
| `hapi` → `volumes: package:/lab-package:ro` | The same volume, read-only, in the server's container. | HAPI only reads |
| `hapi` → `SPRING_APPLICATION_JSON` | `{"hapi":{"fhir":{"implementationguides":{"atcore":{"name":"at.lab.core.r4","version":"0.0.1","packageUrl":"file:///lab-package/at-core.tgz","installMode":"STORE_AND_INSTALL"}}}}}` (`hapi-r5`: `at.lab.core.r5`) | the starter's own mechanism for IGs (`hapi.fhir.implementationguides.<key>`); a JSON value binds the nested map reliably, the dotted environment variable names were not tried; `STORE_AND_INSTALL` stores the package **and** writes its resources to the database |

**What HAPI does at start** (lines of `docker compose logs hapi`; `hapi-r5` says the same with `at.lab.core.r5` and 16 resources):

```
PackageLoaderSvc        : Parsing package .tar.gz (192324 bytes) from file:///lab-package/at-core.tgz
JpaPackageCache         : Indexing StructureDefinition Resource[package/StructureDefinition-at-core-patient.json] with URL: …|2.1.0 …
PackageInstallerSvcImpl : Installing package: at.lab.core.r4#0.0.1
PackageInstallerSvcImpl : Skipping installation of resource StructureDefinition/at-core-ext-patient-religion because of an invalid resource status retired. …
PackageInstallerSvcImpl : -- Created 15 resources of type StructureDefinition
```

From then on the profiles are ordinary resources: `GET /fhir/StructureDefinition` lists them, validation on write uses them
when a resource claims one, and the CapabilityStatement lists each under `rest.resource[].supportedProfile`. In the runs
here they were there as soon as `/fhir/metadata` answered; `LabServer` waits for them anyway before it says *ready*.

**Why the package installer and not a `PUT`.** The obvious way, `PUT /fhir/StructureDefinition/<id>` for each file, fails for
the extension profiles: with request validation on, HAPI refuses them (the `context` of such an extension names a profile
element, `<profile>#Patient`, which its validator calls "not valid"). The installer writes through HAPI's internal storage, not
through the request validation, so it accepts them.

**15 of 16, 16 of 17.** `at-core-ext-patient-religion` has `status: retired` (in both folders), and HAPI skips retired
resources of a package (`validate_resource_status_for_package_upload`, default `true` in the starter's `application.yaml`; not
tried here). The lab's own Example Instances (`testdata/r4`, `testdata/r5`) do not use that profile. The Example Instances of the
`samples` suite do; the lab does not run that suite, and what HAPI makes of them without the profile was not tried.

**Looking at it**

```sh
f=testrunner-server-lab/docker-compose.yml
docker compose -f $f logs at-core-package        # empty when all went well: the script prints nothing (R5: at-core-package-r5)
docker run --rm -v testrunner-lab_package:/out curlimages/curl:8.17.0 tar tzf /out/at-core.tgz   # what is in the package (R5: …_package-r5)
docker compose -f $f logs hapi | grep -E "Installing package|Skipping|Created"                   # what HAPI did with it (R5: hapi-r5)
curl -s 'http://localhost:8090/fhir/StructureDefinition?_elements=url&_count=50'                # what is stored (R5: port 8091)
```

**Changing it**

| You want to | Do |
|---|---|
| add or change a profile | edit `testdata/r4/Profiles` or `testdata/r5/Profiles`, then **Lab: HAPI reset** (`reset R5` for one version). Every `up` runs the packer again, but HAPI reads the package only when *it* starts, so a server that keeps running keeps the old profiles. |
| keep a retired profile | set `hapi.fhir.validate_resource_status_for_package_upload: "false"` in `x-hapi-settings` (not tried) |
| load a second IG | pack it into the volume as a second file and add a second key next to `atcore` in `SPRING_APPLICATION_JSON` |

**Why not download the published package.** HAPI can do that (`name` and `version` without a `packageUrl`, from the registry),
but the published `hl7.at.fhir.core.r4` is **not the same set of profiles**, checked against the registry (for R4; the R5 package
was not looked at – the Example Instances and TestScripts of `testdata/r5` claim `https://fhir.hl7.at/core/r5/…` just as the R4 ones claim `…/r4/…`):

| | published `hl7.at.fhir.core.r4` (only 2.0.0 exists) | `testdata/r4/Profiles` |
|---|---|---|
| canonical of the Patient profile | `http://hl7.at/fhir/HL7ATCoreProfiles/4.0.1/StructureDefinition/at-core-patient` | `https://fhir.hl7.at/core/r4/StructureDefinition/at-core-patient` |
| version | 2.0.0 | 2.1.0 |
| dependencies | `hl7.fhir.r4.core`, `hl7.terminology.r4` 6.2.0, `hl7.fhir.uv.extensions.r4` 5.1.0 | none |

The Example Instances and TestScripts claim the `https://fhir.hl7.at/core/r4/…` profiles in `meta.profile`; a server that only
knows the 2.0.0 URLs does not know them. A download would also need the network when the container starts
([ADR-0027](../adr/0027-server-lab-module.md)). Once a release with the new canonicals is published, `name` and `version` are
a one-line change; the dependencies would then bring HL7's terminology, which removes some of the *value set not found*
warnings (not the Austrian ones from `termgit.elga.gv.at`).

## Writing an experiment

An experiment is a test that runs a **TestScript** with the real runner. `LabScript` writes the TestScript for you, in a few
lines; what comes out is the JSON a hand-written file would be (`script.toJson(FhirVersion.R5)`), written to
`target/lab-results/<r4|r5>/<name>/suite/Test_Scripts/TestScript-<name>-<r4|r5>.json`.

```java
lab.run(LabScript.named("patient-name")
        .fixture("patient", "Patient/HL7ATCorePatientExample03-deceasedBoolean")  // created first, deleted last
        .read("patient")                                                          // GET Patient/<id HAPI gave it>
        .status(200)
        .expression("Patient.name.family", "Bucher")                              // FHIRPath, equals
        .expression("Patient.name.given.count()", Op.GREATER_THAN, "1")
        .path("$.name[0].family", "Bucher")                                       // JSONPath (XPath on XML)
        .header("ETag", Op.NOT_EMPTY)).assertPassed();
```

| Step | Sends |
|---|---|
| `fixture(id, "Type/example")` · `inlineFixture(id, json)` | creates the Example Instance (or your JSON) on the server before the first action, deletes it afterwards |
| `body(id, …)` · `inlineBody(id, json)` | only a body for `create`/`validate`; nothing is created |
| `read(fixture)` · `read(type, id)` · `search(type, "?…")` · `create(fixture)` · `validate(fixture)` · `delete(type, id)` · `capabilities()` · `fetch(url)` | the request; `.xml()` asks for XML, `.as("name")` names the response (else `r1`, `r2`, …) |
| `status(n)` · `statusIn("200,204")` · `header(…)` · `contentType(…)` · `expression(…)` · `path(…)` · `expressionSameAs(…)` · `pathSameAs(…)` | an assertion on the last response, or on `.on("name")` |
| `variableFromExpression/Path/Header(name, …, response)` | `${name}` in later URLs and values |

Operators are `Op.EQUALS`, `NOT_EQUALS`, `IN`, `NOT_IN`, `GREATER_THAN`, `LESS_THAN`, `EMPTY`, `NOT_EMPTY`, `CONTAINS`,
`NOT_CONTAINS`. Examples to copy: `FhirPathOnResourcesIT`, `PathsOnJsonAndXmlIT`, `SearchBundlesIT`, `AtCoreProfilesIT`.
Hand-written TestScripts run the same way: `lab.run("name", suiteFolder)` (they must be TestScripts of the version of the lab).

### One experiment, both versions

A `LabScript` has **no FHIR version**. `lab.run(script)` writes it as a TestScript of the version of the lab it runs on, and a
test class that extends `LabIT` runs **once per version** (`@EachVersion`: `FhirPathOnResourcesIT [R4]`, then `[R5]`,
each against its own server, skipped with the reason when that server is not there). Nothing in the experiment above names a
version; what differs is looked up:

| In an experiment | Gives |
|---|---|
| `lab.version()` | `FhirVersion.R4` or `R5`; `lab.version().release()` is `4.0.1` / `5.0.0` |
| `lab.server().atCoreProfile("at-core-patient")` | `https://fhir.hl7.at/core/r4/StructureDefinition/at-core-patient`, or `…/r5/…` |
| `fixture(id, "Patient/HL7ATCorePatientExample01")` | the file of `testdata/r4/Example_Instances` or of `testdata/r5/Example_Instances` – the two folders have the same names, apart from the negative example (below) |
| `Examples.patientWithTwoSocialSecurityNumbers(lab.server(), true)` | an AT Core Patient that breaks its profile, claiming the profile of the version – `testdata/r5` has no `…NonConformantTestExample` file, and one source for both versions is simpler |

Where R4 and R5 **behave differently**, say so in the test: branch on `lab.version()` and assert each, so the difference is
pinned (see `ofTypeIsRejectedByTheHapiEnginesButIsWorks`, `followingThePagingLinks`, `theServerAnnouncesTheProfilesPerResourceType`).
The R5 TestScript differs from the R4 one in what `LabScript` writes only by `assert.stopTestOnFail`, which R5 requires
(`false`, so an assertion never ends the test, as in R4) and R4 does not have; `LabScriptTest` checks that each version's
JSON is an exact TestScript of that version, without a server.

## Looking at a value: the Probe

An assertion only says *pass* or *fail*. To see **what an expression gives**, use the `Probe`:

```java
try (Probe probe = Probe.connect(FhirVersion.R5)) {                                // Probe.connect() is R4
    Probe.Reply patient = probe.create("Patient/HL7ATCorePatientExample01");   // POST an Example Instance
    patient.fhirPath("Patient.identifier.value");     // FHIRPath Patient.identifier.value  ->  [1234010100, GH:oe…, …]
    probe.getXml("Patient?_summary=count").path("count(//entry)");
    probe.get("metadata").tryFhirPath("CapabilityStatement.rest.resource.type.count()");  // prints errors, does not throw
}
```

The Probe evaluates with the runner's own evaluators – the FHIRPath engine of its version – so the answer is what an
assertion would compare. It deletes what it created when it is closed. `PlaygroundIT` runs once per version, so the output
of every line is there for R4 and for R5 to compare.

## The communication with the server

| Where | What |
|---|---|
| Console, after every run | the report (`LabResult`): each operation and assertion with its request id, then **every exchange** – including the requests for fixtures and clean-up – with request line, status and the folder, which the IDE makes a link |
| `target/lab-results/<r4\|r5>/<name>/run_<time>/communication/<NN>_<script>/REQ-0002_GET_Patient_1034/` | `request.http` and `response.http`: headers and body exactly as exchanged (the runner's communication log); `<script>` ends in `-r4` or `-r5` |
| `target/lab-results/latest` | a link to the folder of the last run, of either version |
| `…/run_<time>/report.html` | the run in a browser; each request id links to its exchange |
| `target/lab-results/wire.log` | **all** exchanges of the last JVM run in one file, in order, R4 and R5 together (the logger `at.hl7.testing.runner.communication`, set in `logback-test.xml`); the `[01_TestScript-<name>-r5]` in front of a line and the port in its URL tell the version |
| `target/lab-results/<r4\|r5>/probe/exchanges/PROBE-0003_GET_Patient_1034/` | the same for the Probe |
| in a test | `result.request("REQ-0002")`, `result.response("REQ-0002")`, `result.exchange("REQ-0002")`, `result.exchanges()` |

## What the experiments found

Behaviour of the runner and of HAPI that is easy to trip over. Each row is pinned by a test, so a change shows up as
a failing test with a name that says what changed. The first part holds on R4 and R5, the second is where they differ.

| You write | What happens | Test |
|---|---|---|
| `Patient.deceased.ofType(boolean)`, `…ofType(Patient)`, `…ofType(dateTime)` | **ERROR** `The type FHIR.boolean is not valid`: the HAPI FHIRPath engines of **R4 and R5** reject `ofType` (`HAPI-0255` in R4, `HAPI-0198` in R5). `is boolean` and `.is(boolean)` work | `FhirPathOnResourcesIT` |
| a FHIRPath or path that gives several values, compared with `equals` | **FAIL** `returned 2 values where one was expected: [Muster, Andreas]`; use `first()`, `count()`, `join(',')` or a filter | `FhirPathOnResourcesIT`, `PathsOnJsonAndXmlIT` |
| `Patient.birthDate` `greaterThan` `1990-12` | **FAIL** `cannot be compared: only '1990-12-24' has a day`; dates of one precision are compared as points in time, offsets included | `FhirPathOnResourcesIT` |
| JSONPath `$.identifier.length()` or `size()` | finds nothing, without an error: only an `empty` assertion notices. Count with FHIRPath `count()` | `PathsOnJsonAndXmlIT` |
| an XPath on a JSON body, or XPath with a prefix (`f:Patient/f:name`) on XML | finds nothing, without an error: `empty` **passes**, `equals` fails with `got 'null'` | `PathsOnJsonAndXmlIT` |
| a JSONPath on an XML body | **ERROR** `is no valid XPath` (the kind of path follows the body, not the path) | `PathsOnJsonAndXmlIT` |
| XPath `string-length(Patient/name/family)` | `0`: FHIR XML keeps values in `value` attributes, the element has no text. Write `…/family/@value` | `PathsOnJsonAndXmlIT` |
| a search twice within a minute | the second may come from HAPI's cache (`x-cache: HIT`) – off in the lab | `SearchBundlesIT` |
| a resource that claims `…/core/r5/…at-core-patient` and breaks it | **422** with the same OperationOutcome as in R4 (`Patient.identifier:socialSecurityNumber: max allowed = 1, but found 2 (from …/core/r5/…)`): the R5 profiles are applied on write | `AtCoreProfilesIT` |
| **R4 and R5 differ:** `Patient.text.div` | R4: the narrative as XHTML text; **R5: no value** – `contains 'Generated Narrative'` **FAILS** with `Expected 'null' to contain …` | `FhirPathOnResourcesIT.theNarrativeIsTextInR4ButHasNoValueInR5` |
| **R4 and R5 differ:** the link to the previous page of a search | `Bundle.link.relation` is `previous` in R4, **`prev`** in R5 (the IANA relation); the next page is `next` in both | `SearchBundlesIT.followingThePagingLinks` |
| **R4 and R5 differ:** `CapabilityStatement.rest.resource.supportedProfile` | R4 lists the installed AT Core profiles only; **R5 lists the profiles of the specification too** (`Observation`: `vitalsigns`, `bmi`, … – 16 of them). To ask for AT Core, filter for `https://fhir.hl7.at/` instead of testing for empty | `AtCoreProfilesIT.theServerAnnouncesTheProfilesPerResourceType` |

## Settings

| Setting | Default | Meaning |
|---|---|---|
| `-Dlab.versions` · `LAB_VERSIONS` | `R4,R5` | the versions the experiments run on, e.g. `R5`; the server of a version that is left out is not started. Also the versions of `LabServerMain` without parameters |
| `-Dlab.fhir-base-url` · `LAB_FHIR_BASE_URL` | the R4 lab server, `http://localhost:8090/fhir` | another R4 server; it is not started or stopped |
| `-Dlab.r5.fhir-base-url` · `LAB_R5_FHIR_BASE_URL` | the R5 lab server, `http://localhost:8091/fhir` | another R5 server; it is not started or stopped |
| `-Dlab.autostart=false` | `true` | do not start the lab servers when they are not running; the tests are skipped |
| `-Dlab.stop-after-run=true` | `true` in Maven builds, off in the IDE | remove the lab servers at the end of the JVM **that this run started** (the others keep running; when none is left, the network and volumes go too) |
| `-Dlab.docker` · `LAB_DOCKER` | `docker` from the PATH, then `~/.rd/bin`, `/usr/local/bin`, `/opt/homebrew/bin`, `/usr/bin` | the Docker CLI; an IDE started from the dock has a short PATH |
| `LAB_HAPI_PORT` · `LAB_HAPI_R5_PORT` | `8090` · `8091` | ports of the R4 and the R5 lab server (also read by the compose file) |

## If something is wrong

| Symptom | Cause and remedy |
|---|---|
| all tests skipped, reason `No FHIR server at …` or `docker … not found` | start the server (**Lab: HAPI up**), or give `-Dlab.docker=/path/to/docker` |
| only the `[R5]` runs are skipped | the R5 server is not there (the R4 one is); `Lab: HAPI up` starts both, or `-Dlab.versions=R4` leaves R5 out |
| `… speaks FHIR 4.0.1, the lab needs R5` | `lab.r5.fhir-base-url` (or `LAB_R5_FHIR_BASE_URL`) names an R4 server, or `LAB_HAPI_R5_PORT` is the port of the R4 one |
| `… does not know the AT Core profiles` | an older container, or another server: **Lab: HAPI reset** |
| port 8090 or 8091 is taken | `LAB_HAPI_PORT=8092` / `LAB_HAPI_R5_PORT=8093` for the IDE and the terminal |
| the servers are slow to come up, `waiting for … ...` for a minute or more | HAPI builds its CapabilityStatement on the first request, and two servers on a small Docker VM (CPUs, memory) slow each other down; wait – the lab does for up to 4 minutes – or give Docker more CPUs, or start one version |
| a search shows resources of an earlier run | the experiment did not delete its data (an aborted run); **Lab: HAPI reset** |
| the run configurations do not run | reload the Maven project; the module `testrunner-server-lab` must be known to the IDE |

## Adding to the lab

* A new experiment: a test in an `*IT` class that extends `LabIT` (connects once per version, skips without a server). It
  runs on R4 and R5; put what differs between them in `if (lab.version() == FhirVersion.R5)`.
* More data: a file in `testdata/r4/Example_Instances` **and** in `testdata/r5/Example_Instances` (also used by the other
  tests), or `inlineFixture(…)` for both.
* More profiles: into `testdata/r4/Profiles` and `testdata/r5/Profiles`, then **Lab: HAPI reset**.
* A test of the lab's own code that needs no server: a `*Test` class (surefire), like `LabScriptTest`.
* When the HAPI release changes, raise the image in `HapiServerIT.IMAGE`, the root `docker-compose.yml` and the lab's
  `docker-compose.yml` (once: `hapi` and `hapi-r5` share it) together with `hapi-fhir.version`, then run the lab: its pinned
  quirks may have gone.
