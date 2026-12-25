---
name: testrunner-validation
description: Profile validation in the FHIR TestScript Runner (TestRunnerOnJava) – the ProfileValidator port, the HL7 Validator CLI in process mode and server mode, where the profiles come from (per-suite Profiles folder and igs), fallback and failure handling, why a green run must prove validation ran (silent-pass protection), and the negative control. Use when working in testrunner-validation-cli, on validateProfileId, on validator settings (testrunner.validation.*, suites[n].igs), or when validation results look wrong or suspiciously green.
---

# Profile validation (ADR-0006, ADR-0011, `docs/validation.md`)

Read when the task needs it:
[where the IGs come from, the package cache and parallel validators](references/package-cache.md) ·
[attach mode and the validators of the workbench](references/attach-mode.md).

`assert.validateProfileId` and (if `validation.validate-test-scripts`, default true) the check of every TestScript
against its FHIR version go through the port `core.spi.ProfileValidator` (`isEnabled`, `description`,
`configurationProblems` – settings that block every run, added to the run's problems ⇒ exit 2; the adapters report
`validator-jar is not set` via `ValidatorArguments.configurationProblems`, `DISABLED` reports none –,
`validate(ValidationRequest(body, fhirVersion, profile, profilesDir, igs))` → `ValidationResult`).
`ProfileValidators.create(ValidationConfig)` picks: disabled ⇒ `ProfileValidator.DISABLED`; `PROCESS` ⇒
`ValidatorCliProfileValidator`; `SERVER` ⇒ `ValidatorServerProfileValidator`; `ATTACH` ⇒ `ValidatorAttachedProfileValidator`.
Implementations must be thread-safe.

## Rule zero: never a silent pass

`validate` throws `ValidatorUnavailableException` when nothing was validated; the engine records `error`. Disabled validation
turns `validateProfileId` into `pass` **with a warning** (`AssertionEvaluator.ValidationSkipped`, an internal exception). An
undeclared profile id is an `error` even then – it is checked before `isEnabled()`. Every path either reads an
OperationOutcome the validator really returned, or ends in an error. Keep it that way.

| PoC silent-pass path | Here |
|---|---|
| Validator did not start, empty stdout read as success | result read from the `-output` OperationOutcome file; no file ⇒ error with exit code and output tail |
| `--novalidator` passed silently | warning in log, JUnit `system-out`, summary |
| Server down / crashed | fallback to process (warning) or error – never pass |
| Answer without issues, or an issue without severity | error: nothing shows that it validated |
| Undeclared profile id | `error` naming declared ids |

## Shared by both modes

* `ValidatorArguments.launcher`: `<java> <jvm-arguments> -jar <validator-jar>` (java = the runner's unless
  `java-executable`).
* `ValidatorArguments.engine`: `-version <major.minor of the TestScript>`, `-tx <terminology-server, default n/a>`,
  `-locale`, `-ig <suite>/Profiles` (if it exists), `-ig` per entry of the suite's `igs`, `extra-arguments`.
* The IGs are **per suite** (`SuiteConfig.profilesDir` + `SuiteConfig.igs`) and travel in every
  `ValidationRequest(body, fhirVersion, profile, profilesDir, igs)`: a TestScript names a profile only by canonical
  URL, never by package/version, so the suite (≈ one IG) supplies the definitions. `igs` needs a pinned
  `fhir-version` (`RunConfiguration.problems()`); the former `testrunner.validation.igs` makes the start fail
  (`TestRunnerAutoConfiguration`) instead of being silently ignored.
* `OperationOutcomeReader` parses the result; errors make it invalid, warnings are logged at DEBUG. No issue at all (the
  validator writes "All OK" when it found nothing) or an issue without a known severity ⇒ `ValidatorUnavailableException`.
* `ValidatorArguments.problems` (jar missing, java not executable) – also reported at start-up by `ValidatorCheck`.

## Process mode (`mode: process`, `ValidatorCliProfileValidator`)

One `java -jar validator_cli.jar <file> ... [-profile <canonical>] -output <file>` per validation in its own temp
folder (`ProcessRunner`), timeout `validation.timeout` (5m). 5–15 s per validation, nearly all package loading.
Nothing shared, so a validator problem only hits that validation. It is also the fallback of the server mode.
The error message keeps the last 15 output lines plus the exception lines before them
(`ValidatorCliProfileValidator.tail`), because a stack trace pushes its own message out of a plain tail.

## The package cache, in short

Validators share `~/.fhir/packages`, and its locking does not hold across processes. So the first validation per `EngineKey`
(FHIR version, profiles folder, IGs) runs alone (`PackageCacheGate`). Do not "fix" a red run by retrying validations or by a
cache folder per validation: [why, and how to verify](references/package-cache.md).

## Server mode (default, `ValidatorServerProfileValidator` + `ValidatorServer`)

* `java -jar validator_cli.jar server <port> <engine args>`; `POST /validateResource[?profile=..]` per validation,
  `POST /stop` to end. One server per `EngineKey` **(FHIR version, profiles folder + igs as one list of `-ig`)** – in practice per suite and version,
  shared by suites with the same definitions – started lazily, `127.0.0.1` on a free port,
  ready when the port accepts connections (`server.startup-timeout`, 5m), one retry if the port was taken.
* 0.1–0.5 s per validation after a 5–7 s start; ≈ 1 GB per server; requests are handled one at a time (parallel
  TestScripts queue). Measured on AT Core R4 (validator 7.0.2): 35.2 s ⇒ 6.2 s.
* Lifetime: application-scoped, `AutoCloseable`; Spring closes it with the context; a JVM shutdown hook destroys
  leftovers. The TestScript check passes the suite's profiles folder and IGs so it lands on the same server.
* Failures:

  | Problem | Behaviour |
  |---|---|
  | does not start / exits / startup-timeout | server marked failed, **not restarted** |
  | process dies while running | marked failed |
  | failed server | `server.fallback-to-process=true` (default): its validations – including the one that hit the failure – run as processes, one WARN log line per server; `false`: `error` whose message names `testrunner.validation.server.fallback-to-process` and `testrunner.validation.mode=process` |
  | HTTP 500 on one validation (e.g. unknown profile) | `error` for that assertion, no fallback |
  | validation exceeds `validation.timeout` (hanging server) | server ended (`ValidatorServer.hanging`) and marked failed ⇒ falls back like a crash; costs one timeout, a short `validation.timeout` (e.g. 1m) surfaces it sooner |

* Why it is the default (ADR-0011 › Update): dev configs used it from the start, `RealValidatorIT` passes in both
  modes (validator 7.0.2, server without fallback), the hang gap is closed, fallback stays on by default.
* Switch off without rebuild: `--testrunner.validation.mode=process`; tests that need process mode set it
  (`EndToEndIT.negativeControlFailsBecauseValidationRuns`).

## Attach mode (`mode: attach`, `ValidatorAttachedProfileValidator`), in short

A server somebody else started: never started, stopped or restarted here, no fallback. It cannot be asked what it has, so
`AttachConfig` declares it, and `validate` refuses a request the declaration does not cover:
[details](references/attach-mode.md).

## The negative control

`config/negative-control.yml` runs `testdata/r4/Test_Scripts/TestScript-testscript-patient-create-negative-at-core.json`;
**it must FAIL** – a validator that passes everything looks exactly like one that works. Its fixture has two social
security numbers (`Patient.identifier:socialSecurityNumber: max allowed = 1, but found 2` against AT Core Patient
2.1.0). The PoC's original control (missing name/gender) passed silently because 2.1.0 dropped those cardinalities.
`EndToEndIT.negativeControlFailsBecauseValidationRuns` and `RealValidatorIT` guard it.

## Tests

* `PackageCacheGateTest` (latches and barriers, no jar), the `ValidatorCliProfileValidatorTest` cold-cache tests (a
  counting `ProcessRunner`) and `ValidatorServerProfileValidatorTest` (shared gate) guard the first-run rule.
* `ValidatorCliProfileValidatorTest`, `ValidatorServerProfileValidatorTest`, `EndToEndIT` use the fake validator
  (`FakeValidatorJar`, see `testrunner-testing`): markers simulate invalid resources, no output, crashes, failing or
  slow start, unknown profile; `FAKE_VALIDATOR_LOG` counts starts and calls.
* `RealValidatorIT` (opt-in via `VALIDATOR_JAR`) runs AT Core R4 incl. the negative control in both modes.

## Not validated

Terminology with the default `-tx n/a` (set e.g. `https://tx.fhir.org/r4`; slower, needs network). `Profiles/`
folders are hand-maintained copies; prefer the published package in the suite's `igs` once its canonical URLs match
the TestScripts'.
