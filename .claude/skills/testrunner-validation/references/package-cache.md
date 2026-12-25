# Packages: IGs, the cache and parallel validators

## Where the IGs come from

* What an `igs` entry needs locally: a package id with version is taken from `~/.fhir/packages` or downloaded once
  from packages.fhir.org (with dependencies); `#dev` (local IG Publisher build), folders and files must exist
  locally. The package must define **the canonical URL the TestScript uses** – the published
  `hl7.at.fhir.core.r4#2.0.0` uses `http://hl7.at/fhir/HL7ATCoreProfiles/4.0.1/...`, the AT Core TestScripts
  `https://fhir.hl7.at/core/r4/...` (2.1.0, so far only `Profiles/` or `#dev`); a mismatch is an `error`.
* A suite with `package-id` (`source.PackageSuites`) gets `igs` = the package, its non-core dependencies, then the
  configured `igs`, and the package's FHIR version; its profiles folder does not exist (skipped as `-ig`). With
  validation on, the runner resolves the dependencies transitively into `~/.fhir/packages` first (verified against
  the registry's SHA-1, ADR-0018) and passes them with the version found (`7.4.x` → `7.4.2`, a missing `dev` →
  `current`), so the validator loads them from the cache; `#current` packages are the CI build the validator would
  pick too.

## The cache and parallel validators (`PackageCacheGate`, `EngineKey`)

The one thing the validators share is `~/.fhir/packages`, and the validator's cache locking does not hold across
processes: on an **empty** cache, validators that start together and install the same package fail each other
(`NoSuchFileException: …lock -> …lock-deletion`, exit 1, `error` "produced no result" – the real cause sits above the
last 15 lines, hence `tail`'s exception lines). So:

* The first validation per `EngineKey` (FHIR version × normalized profiles folder × igs) runs alone: process mode gates
  the whole validation, server mode gates `ValidatorServer.validate` (start + first validation). Others of the key wait
  for it, then run in parallel; a warm key never waits.
* First validations of **different** keys are serialized too (they share core/terminology packages): one validator
  start per additional key, once per run.
* A key is warm once its first validation **returned** (valid or not); if it threw, the key stays cold and the next
  one runs alone again. A failure therefore never lets the rest race on a half-filled cache (cost: a hanging validator
  serializes the timeouts).
* `ValidatorServerProfileValidator` creates one gate and gives it to its `ValidatorCliProfileValidator` fallback; every
  validator instance has its own gate (tests: `new PackageCacheGate()`, `isWarm(EngineKey)`).
* Does not cover separate runner/validator/IG Publisher processes: validate once first. Do not "fix" a red run by
  retrying validations or by a cache folder per validation (rejected, ADR-0006 update 2026-11).
* Verify with the real validator and an empty cache: `TESTRUNNER_VALIDATION_JVMARGUMENTS=-Duser.home=/tmp/fhir-home`
  in front of the `RealValidatorIT` command (see `testrunner-build-and-run`).
