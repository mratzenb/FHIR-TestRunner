# Server lab (`testrunner-server-lab`, ADR-0027)

The guide is `docs/wiki/server-lab.md`; this is what a new experiment needs.

Test-only module (`src/test/java`, package `at.hl7.testing.runner.lab`, nothing depends on it) for experiments against
**real** servers: HAPI v8.12.0-1 by `docker compose`, **R4** (`hapi`, `http://localhost:8090/fhir`) and **R5** (`hapi-r5`,
`http://localhost:8091/fhir`), not Testcontainers (`testrunner-server-lab/docker-compose.yml`). The AT Core
StructureDefinitions of `testdata/r4/Profiles` (15 of 16) and `testdata/r5/Profiles` (16 of 17; the retired
`at-core-ext-patient-religion` is skipped in both) are installed by the starter itself, from a package that a one-shot
`curlimages/curl` container packs (`hapi.fhir.implementationguides`, services `at-core-package` / `at-core-package-r5`; wiki:
*How the AT Core profiles get into HAPI*); `requests_enabled` validates a resource that **claims** a profile (422 +
OperationOutcome), one without a claim is accepted; HAPI's search cache is off.

* **Every `*IT` runs once per FHIR version**: `LabIT` carries `@EachVersion` (`@ParameterizedClass` over
  `LabVersions.enabled()`, `-Dlab.versions`, default `R4,R5`) and `@BeforeParameterizedClassInvocation connect(FhirVersion)`;
  a class needs a `@Parameter` field or JUnit does not resolve the argument for that method. In a test: `lab.version()`,
  `lab.server().atCoreProfile("at-core-patient")` (canonical `…/core/r4/…` or `…/r5/…`), and
  `if (lab.version() == FhirVersion.R5)` where the versions differ – pin both.
* `LabServer.connect(FhirVersion)`: `-Dlab.fhir-base-url` / `-Dlab.r5.fhir-base-url` (`LAB_FHIR_BASE_URL`,
  `LAB_R5_FHIR_BASE_URL`), else the lab's server of that version, started with the Docker CLI if absent (`lab.autostart`,
  `lab.docker`, `LAB_HAPI_PORT`, `LAB_HAPI_R5_PORT`); it checks `CapabilityStatement.fhirVersion` and the AT Core Patient
  profile; no server ⇒ JUnit assumption ⇒ that version's run skipped with the reason. A JVM removes only what **it** started
  at exit when `lab.stop-after-run` (set for failsafe, not in the IDE); child process output goes through `System.out`
  (inherited stdout makes Maven warn "Corrupted channel").
* `LabScript` has **no version**: `Lab.run(script)` writes it as the lab's version (`toJson(FhirVersion)`; R5 adds
  `assert.stopTestOnFail: false`) – `fixture`/`inlineFixture`, `read`/`search`/`create`/`validate`/`delete`/`fetch`,
  `status`/`header`/`expression`/`path`/`*SameAs`, `variableFrom…` – runs it with the real `TestRunner` (validation off,
  suite pinned to the version) into `target/lab-results/<r4|r5>/<name>/run_…/`; `LabResult.assertPassed()`,
  `.assertion(text)`, `.exchanges()`, `.request("REQ-0002")`/`.response(…)`. `Probe.connect(FhirVersion)` sends a request and
  prints what a FHIRPath/JSONPath/XPath gives (the runner's `FhirPathEvaluator` of the version and `PathEvaluator`);
  exchanges in `target/lab-results/<r4|r5>/probe/`, all wire traffic in `target/lab-results/wire.log`.
  `Examples.patientWithTwoSocialSecurityNumbers` is the negative example for both versions (`testdata/r5` has no
  `…NonConformantTestExample`); a new Example Instance needs a file in both `testdata/r4` and `testdata/r5`.
* Pinned quirks (a test each): `ofType(...)` is rejected by the HAPI engines of R4 **and** R5 (`is` works); several values vs
  `equals` ⇒ FAIL listing them; JSONPath `length()`/`size()`, an XPath on JSON and a prefixed XPath find nothing without an
  error (`empty` passes); JSONPath on XML ⇒ ERROR; XPath string functions need `/@value`. **R4 vs R5**: `Patient.text.div`
  has no value in R5; the paging link is `previous` in R4, `prev` in R5; R5 lists the specification's profiles as
  `supportedProfile` too. A HAPI or runner change that moves one fails that test.
* Run it:
  `mvn -B -pl testrunner-server-lab -am verify -Dtest=NoSuchTest -Dsurefire.failIfNoSpecifiedTests=false -Dfailsafe.failIfNoSpecifiedTests=false`
  (+ `-Dit.test='PlaygroundIT#fhirPathOnAResource'`, `-Dlab.versions=R5`); with `-Dtest=` naming
  `LabScriptTest,LabVersionsTest` the two unit tests run as well; IDEA configurations in `.run/` (folder *Lab*; reload the
  Maven project once for the new module). Both HAPI containers need ~3 GiB of the Docker VM; the first request to a fresh
  server takes up to a minute.
