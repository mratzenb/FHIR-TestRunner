# Server lab

[Home](README.md) › Server lab

A place to **play with expressions and paths on the responses of a real FHIR server**: a HAPI FHIR server with the
HL7 AT Core profiles installed, the runner's own FHIRPath, JSONPath and XPath on what it answers, and every exchange
between the runner and the server one click away. It is the Maven module `testrunner-server-lab`
([ADR-0027](../adr/0027-server-lab-module.md)); nothing depends on it.

```mermaid
flowchart LR
    exp["an experiment<br/>LabScript · Probe"] --> runner["TestRunner<br/>(the real one)"]
    runner -- "HTTP" --> hapi[("HAPI FHIR R4<br/>+ AT Core profiles<br/>localhost:8090")]
    hapi --> runner
    runner --> out["target/lab-results/<br/>report · communication/ · wire.log"]
    compose["docker-compose.yml"] -. starts .-> hapi
    prof["testdata/r4/Profiles"] -. installed by HAPI .-> hapi
```

## Quick start (IntelliJ IDEA)

1. **Reload the Maven project** once (Maven tool window › Reload All Maven Projects) so the new module is known. The
   run configurations are in `.run/` and appear under the folder *Lab*.
2. **Lab: HAPI up** starts the server (~30 s the first time; the image `hapiproject/hapi:v8.12.0-1` is the one
   `HapiServerIT` uses). You can skip this: the tests start it themselves when it is not running.
3. **Lab: playground** runs `PlaygroundIT`: change an expression, run again, read the console. Or run one method
   from the gutter.
4. **Lab: all experiments** runs every test of the module (the pinned experiments, ~5 s with the server up).
5. **Lab: HAPI down** removes the server and its data, **Lab: HAPI reset** does down and up (needed after a change
   of `testdata/r4/Profiles`, which HAPI reads only when it starts).

Without the IDE: `docker compose -f testrunner-server-lab/docker-compose.yml up -d hapi`, then

```sh
mvn -B -pl testrunner-server-lab -am verify -Dtest=NoSuchTest -Dsurefire.failIfNoSpecifiedTests=false -Dfailsafe.failIfNoSpecifiedTests=false
# one test: add  -Dit.test='PlaygroundIT#fhirPathOnAResource'  (and keep the two flags above)
```

A `mvn verify` of the whole project runs the lab tests too, when it can reach or start a server; without Docker they
are skipped with the reason and the build stays green. A build that had to start the server stops it again afterwards.

## The server

`testrunner-server-lab/docker-compose.yml` – HAPI FHIR JPA server (R4) on `http://localhost:8090/fhir` (`LAB_HAPI_PORT`
changes the port), data in memory.

| What | How | Why |
|---|---|---|
| AT Core profiles | the 16 StructureDefinitions of `testdata/r4/Profiles` are packed into an IG package by a one-shot container and installed by HAPI at start (`hapi.fhir.implementationguides`) | one source for the profiles; the canonical URLs are those of the TestScripts (`https://fhir.hl7.at/core/r4/…`). A REST `PUT` of the extension profiles is refused by the request validation below, the installer is not |
| Validation on write | `hapi.fhir.validation.requests_enabled` | a resource that **claims** a profile (`meta.profile`) is validated against it: `422` + OperationOutcome if it does not conform |
| No profile claimed | accepted as it is | the server does not make `Patient` require AT Core (`AtCoreProfilesIT.aResourceThatClaimsNoProfileIsAcceptedWhatItContains`) |
| Search cache off | `reuse_cached_search_results_millis: -1` | HAPI otherwise answers an identical search from its cache for a minute (response header `x-cache: HIT`), with the resources of the first one |
| Lenient integrity | the same three settings as `HapiServerIT` | fixtures reference resources that are not on the server |

Terminology is not on the server: value sets such as `https://termgit.elga.gv.at/…` are *not found*, which are
warnings in the OperationOutcome, not errors.

To use **another server**, name it with `-Dlab.fhir-base-url=<base url>` (or `LAB_FHIR_BASE_URL`); it must know the AT
Core Patient profile, else the tests are skipped saying so.

## Writing an experiment

An experiment is a test that runs a **TestScript** with the real runner. `LabScript` writes the R4 TestScript for
you, in a few lines; what comes out is the JSON a hand-written file would be (`script.toJson()`), written to
`target/lab-results/<name>/suite/Test_Scripts/`.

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
Hand-written TestScripts run the same way: `lab.run("name", suiteFolder)`.

## Looking at a value: the Probe

An assertion only says *pass* or *fail*. To see **what an expression gives**, use the `Probe`:

```java
try (Probe probe = Probe.connect()) {
    Probe.Reply patient = probe.create("Patient/HL7ATCorePatientExample01");   // POST an Example Instance
    patient.fhirPath("Patient.identifier.value");     // FHIRPath Patient.identifier.value  ->  [1234010100, GH:oe…, …]
    probe.getXml("Patient?_summary=count").path("count(//entry)");
    probe.get("metadata").tryFhirPath("CapabilityStatement.rest.resource.type.count()");  // prints errors, does not throw
}
```

The Probe evaluates with the runner's own evaluators, so the answer is what an assertion would compare. It deletes
what it created when it is closed.

## The communication with the server

| Where | What |
|---|---|
| Console, after every run | the report (`LabResult`): each operation and assertion with its request id, then **every exchange** – including the requests for fixtures and clean-up – with request line, status and the folder, which the IDE makes a link |
| `target/lab-results/<name>/run_<time>/communication/<NN>_<script>/REQ-0002_GET_Patient_1034/` | `request.http` and `response.http`: headers and body exactly as exchanged (the runner's communication log) |
| `target/lab-results/latest` | a link to the folder of the last run |
| `…/run_<time>/report.html` | the run in a browser; each request id links to its exchange |
| `target/lab-results/wire.log` | **all** exchanges of the last JVM run in one file, in order (the logger `at.hl7.testing.runner.communication`, set in `logback-test.xml`) |
| `target/lab-results/probe/exchanges/PROBE-0003_GET_Patient_1034/` | the same for the Probe |
| in a test | `result.request("REQ-0002")`, `result.response("REQ-0002")`, `result.exchange("REQ-0002")`, `result.exchanges()` |

## What the experiments found

Behaviour of the runner and of HAPI that is easy to trip over. Each row is pinned by a test, so a change shows up as
a failing test with a name that says what changed.

| You write | What happens | Test |
|---|---|---|
| `Patient.deceased.ofType(boolean)`, `…ofType(Patient)`, `…ofType(dateTime)` | **ERROR** `HAPI-0255: The type FHIR.boolean is not valid`: the HAPI R4 FHIRPath engine rejects `ofType`. `is boolean` and `.is(boolean)` work | `FhirPathOnResourcesIT` |
| a FHIRPath or path that gives several values, compared with `equals` | **FAIL** `returned 2 values where one was expected: [Muster, Andreas]`; use `first()`, `count()`, `join(',')` or a filter | `FhirPathOnResourcesIT`, `PathsOnJsonAndXmlIT` |
| `Patient.birthDate` `greaterThan` `1990-12` | **FAIL** `cannot be compared: only '1990-12-24' has a day`; dates of one precision are compared as points in time, offsets included | `FhirPathOnResourcesIT` |
| JSONPath `$.identifier.length()` or `size()` | finds nothing, without an error: only an `empty` assertion notices. Count with FHIRPath `count()` | `PathsOnJsonAndXmlIT` |
| an XPath on a JSON body, or XPath with a prefix (`f:Patient/f:name`) on XML | finds nothing, without an error: `empty` **passes**, `equals` fails with `got 'null'` | `PathsOnJsonAndXmlIT` |
| a JSONPath on an XML body | **ERROR** `is no valid XPath` (the kind of path follows the body, not the path) | `PathsOnJsonAndXmlIT` |
| XPath `string-length(Patient/name/family)` | `0`: FHIR XML keeps values in `value` attributes, the element has no text. Write `…/family/@value` | `PathsOnJsonAndXmlIT` |
| a search twice within a minute | the second may come from HAPI's cache (`x-cache: HIT`) – off in the lab | `SearchBundlesIT` |

## Settings

| Setting | Default | Meaning |
|---|---|---|
| `-Dlab.fhir-base-url` · `LAB_FHIR_BASE_URL` | the lab server, `http://localhost:8090/fhir` | another server; it is not started or stopped |
| `-Dlab.autostart=false` | `true` | do not start the lab server when it is not running; the tests are skipped |
| `-Dlab.stop-after-run=true` | `true` in Maven builds, off in the IDE | remove the lab server at the end of the JVM **if this run started it** |
| `-Dlab.docker` · `LAB_DOCKER` | `docker` from the PATH, then `~/.rd/bin`, `/usr/local/bin`, `/opt/homebrew/bin`, `/usr/bin` | the Docker CLI; an IDE started from the dock has a short PATH |
| `LAB_HAPI_PORT` | `8090` | port of the lab server (also read by the compose file) |

## If something is wrong

| Symptom | Cause and remedy |
|---|---|
| all tests skipped, reason `No FHIR server at …` or `docker … not found` | start the server (**Lab: HAPI up**), or give `-Dlab.docker=/path/to/docker` |
| `… does not know the AT Core profiles` | an older container, or another server: **Lab: HAPI reset** |
| port 8090 is taken | `LAB_HAPI_PORT=8091` for the IDE and the terminal |
| a search shows resources of an earlier run | the experiment did not delete its data (an aborted run); **Lab: HAPI reset** |
| the run configurations do not run | reload the Maven project; the module `testrunner-server-lab` must be known to the IDE |

## Adding to the lab

* A new experiment: a test in an `*IT` class that extends `LabIT` (connects once per class, skips without a server).
* More data: a file in `testdata/r4/Example_Instances` (also used by the other tests), or `inlineFixture(…)`.
* More profiles: into `testdata/r4/Profiles`, then **Lab: HAPI reset**.
* When the HAPI release changes, raise the image in `HapiServerIT.IMAGE`, the root `docker-compose.yml` and the lab's
  `docker-compose.yml` together with `hapi-fhir.version`, then run the lab: its pinned quirks may have gone.
