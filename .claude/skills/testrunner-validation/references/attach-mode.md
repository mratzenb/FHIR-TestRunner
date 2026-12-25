# Attach mode and the workbench (ADR-0035)

## `mode: attach`, `ValidatorAttachedProfileValidator`

A validator server that **somebody else started** (`validator_cli.jar server <port> -version … -ig …`): same protocol as the
managed server (`ValidatorHttp`: `POST /validateResource[?profile=]`), but it is **never started, stopped or restarted**, no
jar, no process, no fallback. A running server cannot be asked what it has, so `testrunner.validation.attach`
(`AttachConfig`) declares it: `url`, `fhir-version` (R4…), `igs` (as in `suites[n].igs`), `allow-remote` (default false: only
a loopback host).

* `validate` refuses by throwing `ValidatorUnavailableException` (⇒ `error`, "Not validated: …") **before** sending: a
  request of another FHIR version (`… is for FHIR R4, there is no validator for FHIR R5`), or a suite IG the declaration
  lacks (`… does not declare the IG x`; the suite's profiles folder counts, if it is a folder, by absolute path; IGs compare
  as package ids as written, folders and files as absolute normalised paths; a superset is fine; for a package suite every
  resolved dependency has to be declared). Never against fewer definitions than the suite has, never a pass.
* A server that is gone / does not answer within `validation.timeout` / answers HTTP 500 (unknown profile) ⇒ `error` naming
  the URL; the server is not touched; closing the validator only closes its HTTP client.
* `configurationProblems()` (the run does not start, exit 2) and `ProfileValidators.problems` name
  `testrunner.validation.attach.url` (missing, not http(s), another machine without `allow-remote`, nothing answers within 2
  s) and `attach.fhir-version`.
* Tests: `ValidatorAttachedProfileValidatorTest` against `FakeValidatorServer` (testrunner-test-support: the fake as a
  separate process on a free port, `url()`, `validations()`, `isRunning()`);
  `EndToEndIT.negativeControlFailsWithAnAttachedValidator` (profiles folder declared ⇒ FAIL as it must),
  `…IsNotValidatedNeverAPass` (not declared ⇒ ERROR), `…StopsTheRunBeforeItStarts`.

## In the workbench

`workbench.validate.Validators` routes a validation by FHIR version and the suite's IGs through the core's `ProfileValidator`
(attached profiles of the workspace first, then the managed one from `workbench.validation.*`); the adapter's own refusal is
the reason shown, so *not validated* never means "validated against fewer definitions". The request is a run's
(`ValidationRequest` with the IGs as `name#resolvedVersion` and the suite's `Profiles/`); a profile no suite IG defines is
*not validated* without calling the validator. `ValidationResult.Issue` has `line`/`col` (from
`operationoutcome-issue-line/-col`, `OperationOutcomeReaderTest`). The **negative control** of a workbench validator is
`POST /validators/{id}/check`: valid for a TestScript with `url`/`name`/`status`, invalid without `name`/`status` – a
validator that is valid for both is *not ready*. Only `ProfileValidators` and `ValidatorAttachedProfileValidator` may be used
by the services (`ValidatorBackends`; architecture rule). Skill `testrunner-workbench` › Authoring.
