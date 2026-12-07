# ADR-0027: Server lab – a module to play with the runner against HAPI FHIR with the AT Core profiles

## Context
The runner's tests need no FHIR server ([ADR-0009](0009-testing.md)); `HapiServerIT` is the one test against a real
server and only checks that the samples pass. What was missing is a place to **try expressions and paths on the
responses of a real server** – FHIRPath, JSONPath and XPath on what HAPI answers for AT Core resources, search
Bundles and OperationOutcomes – and to see the exchanged bytes, quickly and repeatedly, from the IDE.

Wishes: a separate Maven module; the HAPI FHIR starter as the server, with the AT Core profiles registered for the
resource types; an IDE run configuration; easy access to the communication between runner and server.

Findings on the way that shaped the design:
* HAPI's request validation refuses the AT Core **extension** definitions on a REST `PUT`: their `context` names
  profile elements (`<profile>#Patient`), which the validator calls "not valid". Installing the same definitions as an
  IG package at start-up works, since the package installer does not go through request validation.
* `hapi.fhir.enable_repository_validating_interceptor` builds its rules from the StructureDefinitions stored when the
  bean is created, which is before an IG is installed at start-up: on an empty in-memory database it has no rules.
* HAPI answers an identical search from its cache for a minute (`x-cache: HIT`), with the resources the first one
  found, so "create, search, delete" experiments see stale Bundles.
* Testcontainers needs `DOCKER_HOST` and `TESTCONTAINERS_DOCKER_SOCKET_OVERRIDE` on Rancher Desktop and Colima, which an
  IDE started from the dock does not get from `~/.zshrc` (`docs/wiki/build-and-test.md#docker-on-macos`).

## Decision
* **A module of its own, `testrunner-server-lab`, test code only** (`src/test/java`, like `testrunner-test-support`).
  Nothing depends on it, so it is in `<modules>` but not in `dependencyManagement`. Its tests are `*IT`; they connect
  to the lab server and are **skipped with the reason** when there is none (JUnit assumption), so a build without
  Docker stays green.
* **The server is HAPI v8.12.0-1 by `docker compose`, not Testcontainers** (`testrunner-server-lab/docker-compose.yml`,
  the release `HapiServerIT` uses). It stays up between runs – the start takes ~30 s, a run ~5 s – and needs neither
  Ryuk nor a socket override. `LabServer` starts it with the Docker CLI when it is not running (found on the PATH or in
  the usual install places; `lab.docker`), `LabServerMain` is behind the IDE run configurations *up*, *down*, *reset*.
  A Maven build that started the server removes it at the end (`lab.stop-after-run`, set for failsafe); one that found it
  running leaves it. Another server: `lab.fhir-base-url`.
* **AT Core comes from `testdata/r4/Profiles`**, packed into an IG package by a one-shot container and installed by
  HAPI itself (`hapi.fhir.implementationguides`, `file:` URL), so the canonical URLs are those of the TestScripts
  (`https://fhir.hl7.at/core/r4/…`, not those of the published 2.0.0 package) and the folder stays the one source.
* **Validation on write is `hapi.fhir.validation.requests_enabled`**: a resource that claims a profile is validated
  against it (`422` + OperationOutcome). A resource that claims none is accepted; the lab does not make a resource type
  *require* its profile, because that rule needs a persistent database and a second start (see below). The search cache
  is off; integrity checks are off as in `HapiServerIT`.
* **Experiments run through the real `TestRunner`** (library API, `TestRunners.create`), with the runner's profile
  validation off – the server validates, that is what the lab looks at. `LabScript` writes the R4 TestScript in a few
  lines; its JSON is what a hand-written file would be, and hand-written suites run the same way (`Lab.run(name, dir)`).
  Results go to `target/lab-results/<name>/run_<time>/` with the runner's own communication log; `latest` links the last
  run, `wire.log` collects every exchange (logger `at.hl7.testing.runner.communication`), and the console report lists
  each exchange with its folder.
* **A `Probe` shows what an expression gives**, using the runner's evaluators (`FhirPathEvaluator` of the R4 module,
  `PathEvaluator`) and `CommunicationLog`. Both classes are public but outside the *core API* of
  [ArchitectureTest](../wiki/modules/testrunner-app.md); that rule is for the modules the application is made of, and the
  lab is a leaf of test code that the test does not analyse. Using them is the point: the answer must be what an
  assertion would compare.
* **The experiments pin what the runner and HAPI do today**, quirks included (`ofType` rejected by the HAPI R4 engine,
  JSONPath functions finding nothing, a prefixed XPath finding nothing, …), each in a test whose name says so. A HAPI or
  runner change that alters one fails that test and says what moved.

## Alternatives
* *Testcontainers, as `HapiServerIT`* – self-contained and cleans up after itself, but the container is gone after
  every run (30 s each), and on Rancher Desktop or Colima it needs environment variables that the IDE lacks. Compose is
  the lab's choice; `HapiServerIT` stays as it is.
* *`PUT` the StructureDefinitions after the start* – refused for the extension definitions while request validation is
  on; with it off, claims are not validated, which is the feature of the lab.
* *The published package `hl7.at.fhir.core.r4`* – its canonical URLs differ from the TestScripts', and it needs the network.
* *Make the resource types require their profile* (`enable_repository_validating_interceptor`) – only after a second
  start of the server on a persistent database (the rules read the stored definitions once); too much machinery for the
  lab. The test `aResourceThatClaimsNoProfileIsAcceptedWhatItContains` pins the difference.
* *Experiments as TestScript files only* – the JSON of an assertion is ten lines; the builder keeps an experiment to
  one. Files remain possible.
* *An in-process HAPI server* – the JPA starter is a Spring Boot application with a large dependency tree of its own,
  which would sit beside this build's Spring Boot 4 and HAPI libraries; the image keeps the two apart.

## Consequences
* The lab needs Docker and a pull of two images (HAPI, ~600 MB, and `curlimages/curl`); without them its tests are
  skipped. Where Docker is available – the `verify` job of CI – they run; the server starts in ~25 s, so expect the
  build to take about a minute longer.
* The HAPI image is now named in three places: `HapiServerIT.IMAGE`, the root `docker-compose.yml` and the lab's
  `docker-compose.yml`; raise them together with `hapi-fhir.version`. Dependabot does not read the compose files.
* The pinned quirks are a test of the HAPI release as much as of the runner; a HAPI upgrade may move some.
* The IDE needs the Maven project reloaded once to know the module; the run configurations are in `.run/`.
* The lab is where an expression or path question about the runner gets answered first; behaviour found there that
  should change goes to the engine with a test of its own (the lab pins it meanwhile).
* The [workbench](0028-workbench-vision-and-scope.md) (proposed) is the successor of `Probe` and `LabScript`: once its
  services exist, the lab's tests call them and the lab stays the test bed against a real server.

## Update 2026-12: the lab runs on R5 too
The lab was R4 only, which left the question "does that hold on R5?" to guesswork – and the runner has an R5 module, R5
AT Core TestScripts and `testdata/r5`. It now has a second server and runs every experiment on both versions.

* **One compose file, a server per version.** `hapi` (R4, port 8090) stays as it was; `hapi-r5` (port 8091,
  `LAB_HAPI_R5_PORT`) has `hapi.fhir.fhir_version: R5` and the profiles of `testdata/r5/Profiles`, packed by
  `at-core-package-r5` into the volume `package-r5` (canonical `https://fhir.hl7.at/core/r5`, package `at.lab.core.r5`,
  `fhirVersions` 5.0.0). The settings of the two servers and the packer are shared with YAML anchors, so a setting changes in
  one place; the packer takes its manifest from three environment variables. 16 of the 17 R5 profiles are installed (the same
  retired religion extension is skipped). Same image, same `requests_enabled` validation, same search cache setting.
* **`LabScript` has no FHIR version; it is written as one.** `Lab.run(script)` writes the TestScript as the version of its
  server (`toJson(FhirVersion)`): R4 as before, R5 the same plus `assert.stopTestOnFail: false`, which R5 requires and R4 does
  not have. Everything else the builder says is the same element in both. The suite is pinned to the version
  (`SuiteConfig.fhirVersion`), so the runner reads the TestScript with that version's module and nothing is detected by
  chance. Results go to `target/lab-results/<r4|r5>/…`, and the version is in the file name of the TestScript
  (`TestScript-<name>-r5.json`), which is what the runner puts into the log lines of `wire.log`. `LabScriptTest` checks without
  a server that each version's JSON is an exact TestScript of that version, and that the R5 one is not an exact R4 one.
* **Every experiment runs once per version** – JUnit's `@ParameterizedClass` on `LabIT` (`@EachVersion`, the versions from
  `-Dlab.versions`, default `R4,R5`). One class, one body, the version only where the two differ, and then in the test, which
  pins both behaviours. The run of a version without a server is skipped with the reason, the other still runs.
  `PlaygroundIT` runs per version too, so the output of R4 and R5 can be compared line by line.
* **A server is started when its version is first used**, only that one, and **a build removes only what it started**: an R4
  server that was running stays when the build had to start R5 (`docker compose rm` of the services of the versions started;
  `down -v` once no lab container is left). The IDE configurations *up*, *down* and *reset* take every enabled version, or the
  ones named (`up R5`).
* **A server is checked for its version.** `LabServer` reads `CapabilityStatement.fhirVersion` and skips with
  `… speaks FHIR 4.0.1, the lab needs R5` if it does not match, because `-Dlab.r5.fhir-base-url` may be set to anything. The
  first request to a fresh HAPI builds its CapabilityStatement (2 MB R4, 4 MB R5) and took up to 66 s with both servers
  starting on 2 CPUs; asking again every 13 s, as the 10 s timeout did, leaves each request that was given up on to be
  worked on regardless, so that request now waits up to 3 minutes.
* **The negative example is built in the lab** (`Examples.patientWithTwoSocialSecurityNumbers`) for both versions, because
  `testdata/r5` has no `…NonConformantTestExample` and the lab should not add testdata for itself.

What R5 showed (each pinned, [guide](../wiki/server-lab.md#what-the-experiments-found)): the HAPI R5 engine rejects `ofType`
too, so the statement above was about R4 only (ADR-0028 and [ADR-0033](0033-fhir-version-and-testscript-encoder.md) now say R4
and R5);
`Patient.text.div` has no value in R5; the paging link back is `prev`, not `previous`; HAPI R5 lists the specification's own
profiles as `supportedProfile`. The R5 profiles are applied on write exactly like the R4 ones.

**Alternatives considered.** *R5 classes next to the R4 ones* (`FhirPathOnResourcesR5IT`…) – every experiment twice, and the
difference between the versions would be in two files instead of an `if` beside the assertion it concerns. *A second compose
file or project for R5* – two packers to keep alike, and a separate network and `down -v` per version for nothing the single
file does not give with service names. *Starting both servers whenever one is needed* – saves some of the ~35 s a second start
costs on a cold build, costs ~1.7 GiB more for a run that wanted one version (`lab.versions=R4` would be the only way out).
*`LabScript` per version* (a `LabScript.r5(...)`) – the experiments would name the version they should not care about.

**Consequences.** A cold `mvn verify` of the lab starts two containers (about 1 GiB and 1.7 GiB of memory on top of the
build, measured with `docker stats`; the Docker VM of Rancher Desktop had 5.8 GiB and 2 CPUs) and waits ~35 s more for the
second one. Every experiment doubles its runs (80 test runs instead of 39, ~10 s with the servers up). New experiments that use
a file of `testdata` need it in both `r4` and `r5`. `HapiServerIT`, which also has an R5 container, is unchanged. R6 would be
a third service, a `FhirVersion` in `LabServer`'s table and the module on the class path.
