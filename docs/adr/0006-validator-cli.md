# ADR-0006: Profile validation with the HL7 Validator CLI as an external process

Extended by [ADR-0011](0011-validator-server-mode.md) (server mode, the default since 2026-10). This ADR describes
`testrunner.validation.mode=process`, the original default and the fallback of the server mode.

## Context
The PoC calls `validator_cli.jar` per assertion and parses stdout. Options: keep the CLI (jar path configurable),
or embed the validator library (`ca.uhn.hapi.fhir:org.hl7.fhir.validation`).

## Decision
* Port `ProfileValidator`; adapter `ValidatorCliProfileValidator` runs the CLI as a process, jar path
  `testrunner.validation.validator-jar`.
* The result is read from the OperationOutcome the validator writes with `-output` – not from stdout. No output file
  is an error (`ValidatorUnavailableException`), never a pass.
* `-version` comes from the TestScript; `-ig <suite>/Profiles`, further `-ig`, `-tx`, `-locale` and extra
  arguments are configurable. Each validation works in its own temp folder (thread-safe).

## Alternatives
* *Embedded validator library* – ~100× faster after warm-up (one engine, packages loaded once) and no process
  handling. But: large dependency set with frequent releases, needs careful packaging of IGs/packages, couples the
  runner's Java and dependency versions to the validator's, and behaves subtly differently from the CLI IG authors
  use. Deferred; it is a drop-in `ProfileValidator`.
* *Validator in server mode* (`validator_cli.jar server`, HTTP) – fast and isolated, same port. **Added as an
  option**, see [ADR-0011](0011-validator-server-mode.md).

## Consequences
* Each validation (`validateProfileId` and the check of each TestScript) costs 5–15 s in this mode, nearly all of
  it package loading (measured with validator 6.10.4 and 7.0.2); `testrunner.validation.mode=server` (ADR-0011)
  pays that once per server instead.
* This mode stays the default and the fallback of the server mode: nothing is shared between validations except the
  package cache (see the update below), so a validator problem affects only the validation that hit it.
* Upgrading the validator = replacing a file, no rebuild.
* The adapter is testable without the real validator (`FakeValidatorJar`), and with it (`RealValidatorIT`).

## Update 2026-11: the package cache is shared
With `testrunner.execution.parallelism` above 1 and an empty `~/.fhir/packages`, several validator processes install the
same packages at once. The validator's cache locking does not hold across processes: all but one died with
`NoSuchFileException: …lock -> …lock-deletion` (exit code 1), seen in the nightly `RealValidatorIT`. The first validation
of each FHIR version, profiles folder and IGs now runs alone (`PackageCacheGate`); the others wait for it, then run in
parallel. Same rule in server mode ([ADR-0011](0011-validator-server-mode.md)). The error message of a validator that
produced no result also names the exception from before the last 15 output lines.

Rejected: retrying a failed validation (it races again, nondeterministically), a cache folder per validation (every
validation would download the packages), a file lock on the cache in the runner (the validator writes there itself, and
other tools use it too).

## Update 2026-12: a third mode
`validation.mode=attach` uses a validator server that is already running and never starts it: [ADR-0035](0035-validating-testscripts-with-a-local-validator.md)
(update 2026-12). The rule of this ADR holds for it too – what was not validated is never a pass: another FHIR version or an IG the
declaration lacks is an `error` that says *Not validated*.
