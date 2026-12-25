# Profile validation

`assert.validateProfileId` checks a response (or fixture) against a profile declared in `TestScript.profile`.
Optionally every TestScript is validated against its FHIR version before it runs
(`testrunner.validation.validate-test-scripts`). Both go through the port `ProfileValidator`, implemented with the
HL7 FHIR Validator CLI in one of two modes: long-running validator servers (default,
[ADR-0011](adr/0011-validator-server-mode.md)) or one process per validation ([ADR-0006](adr/0006-validator-cli.md)),
which is also the fallback of a failed server.

## Setup

* Download the validator (≈ 200 MB) and point `testrunner.validation.validator-jar` at it:
  ```sh
  curl -L -o validator_cli.jar https://github.com/hapifhir/org.hl7.fhir.core/releases/latest/download/validator_cli.jar
  ```
* The validator is started with the Java running the runner (≥ 25 here, the validator needs ≥ 17);
  `testrunner.validation.java-executable` overrides it.
* On its first run the validator downloads the FHIR core packages into `~/.fhir/packages`; afterwards it works offline.
  Validators that start together on an empty cache would fail each other, so the runner lets the first validation of
  each configuration run alone, see [Validator processes and the package cache](#validator-processes-and-the-package-cache).
* The definitions a profile needs come from the suite (see [Where the profiles come from](#where-the-profiles-come-from)).
* The FHIR version (`-version 4.0` / `5.0`) is the version of the TestScript – the PoC's `validation.fhirVersion`
  setting and the bugs from forgetting it are gone.

If validation is enabled and `validator-jar` is not set, the run does not start (exit code 2): the adapter reports
it as `ProfileValidator.configurationProblems()`. At start-up, `ValidatorCheck` warns if the jar or java is missing
(both modes); each validation is then an `error`. The first
lines of every run log name the mode in use (`Profile validation: …`).

## Where the profiles come from

A TestScript names a profile only by its canonical URL (`TestScript.profile`); it does not say which IG package
and version define it, and an R4 TestScript has no element for that. The validator, however, can only validate
against definitions it has loaded with `-ig`. So the definitions are configured **per suite**, since a suite is
typically one IG:

```yaml
testrunner:
  suites:
    - name: at-core-r4
      base-dir: testdata/r4
      fhir-version: R4                    # required when igs is set: packages are bound to one FHIR version
      profiles-dir: Profiles              # default; passed as -ig if the folder exists
      igs: ["hl7.at.fhir.core.r4#2.0.0"]  # further -ig: package ids, folders or files
```

Each validation of a suite's TestScripts gets `-ig <profiles-dir>` followed by one `-ig` per `igs` entry. Suites
do not see each other's IGs, so two suites can use different IGs or versions of one IG. An `igs` entry can be:

| Entry | Resolved by the validator | Network |
|---|---|---|
| package id with version, `hl7.at.fhir.core.r4#2.0.0` | package cache `~/.fhir/packages`, else downloaded from the package registry (packages.fhir.org) together with its dependencies | first use only |
| package id with `#dev` | package cache: a locally built IG (the IG Publisher puts it there); never published | no |
| package id with `#current` | latest CI build (build.fhir.org) | yes, to check for a newer build |
| package id without version | latest version in the cache, else the latest published one; avoid, the result changes when a new version is cached | maybe |
| folder or file | read as it is (StructureDefinitions, ValueSets, …) | no |
| URL of an IG | downloaded | yes |

So the definitions do not need to be local beforehand: a package id is downloaded once into `~/.fhir/packages` and
used offline afterwards. Only the `Profiles/` folder, folders/files and `#dev` packages must exist locally. A package
that cannot be resolved makes the validator fail to start, which is an `error`, never a pass.

**The canonical URLs must match.** The validator looks the profile up by the canonical URL in the TestScript, so
the package has to define exactly that URL. Example: the AT Core R4 TestScripts reference
`https://fhir.hl7.at/core/r4/StructureDefinition/at-core-patient` (AT Core 2.1.0), but the latest *published*
package `hl7.at.fhir.core.r4#2.0.0` uses `http://hl7.at/fhir/HL7ATCoreProfiles/4.0.1/StructureDefinition/at-core-patient`.
With only that package, the validator tries to fetch the URL from the web and the assertion is an `error`. Until
2.1.0 is published, these TestScripts need the `Profiles/` copies or the locally built `hl7.at.fhir.core.r4#dev`
(validated with the latter: the negative control fails with the socialSecurityNumber error, as it should).

**Suites read from a package** (`package-id`, see [configuration.md](configuration.md#suites-from-fhir-packages))
need no `igs`: the package itself and its dependencies are the suite's IGs, and the FHIR version comes from the
package. The TestScripts of a published IG and its profiles then match by construction – both are in the package.
The runner resolves those dependencies before the run, transitively and verified against the registry's checksum, and
passes them with the version it found ([ADR-0018](adr/0018-package-resolution.md)), so the validator loads them from
the cache. `package-id: hl7.at.fhir.core.r4#current` tests the CI build of an IG before it is published.

**Server mode:** a server is bound to the `-ig` arguments it was started with, so there is one server per FHIR
version, profiles folder and IGs – in practice one per suite and FHIR version. Suites with the same definitions share a
server, also if the folder is the `Profiles/` of one suite and an IG of the other.

## Process mode, server mode and attach mode

| | `mode: process` | `mode: server` (default) |
|---|---|---|
| How | `java -jar validator_cli.jar <file> ... -output <file>` per validation | `java -jar validator_cli.jar server <port> ...` once per FHIR version, profiles folder and IGs; `POST /validateResource` per validation |
| Cost per validation | 5–15 s (loads packages every time) | 0.1–0.5 s after a start-up of 5–7 s |
| AT Core R4 suite, parallelism 1 / 3 (measured, validator 7.0.2) | 35.2 s / 18.1 s | 6.2 s / 6.6 s |
| Parallel validations | Run in parallel, one JVM each | Queue on the server (one request at a time) |
| Isolation | Nothing shared except the package cache | One JVM per server, ≈ 1 GB, lives as long as the application |
| First validation of a configuration | Runs alone (empty package cache) | The server start and the first validation run alone |
| On failure | That validation is an `error` | Server failed ⇒ fall back to process mode (default) or `error`; see below |

```yaml
testrunner:
  validation:
    mode: server                      # process | server
    jvm-arguments: [-Xmx2g]           # validator JVM, both modes
    server:
      startup-timeout: 5m             # first start may download packages
      fallback-to-process: true       # false: server problems are errors instead
```

Server mode is the default (it was opt-in until it had proven itself, see ADR-0011). If it misbehaves:

1. It falls back by itself: a server that does not come up within `startup-timeout`, whose process dies, or that
   does not answer a validation within `validation.timeout` is ended, marked failed and **not restarted**; its
   validations continue as one process each, with one warning in the log naming the reason (including the server's
   last output lines).
2. Switch it off with `--testrunner.validation.mode=process` – no rebuild, no other change.
3. To make server problems visible instead of absorbed (e.g. in CI while evaluating the mode), set
   `server.fallback-to-process=false`; they are then reported as `error`s naming both switches.

A problem with one validation on a running server (e.g. HTTP 500 for an unknown profile) is reported for that
assertion only, without fallback, since the process mode would fail the same way.

**A hanging server** (a validation that exceeds `validation.timeout`) is ended and falls back like a crashed one;
the server works one request at a time, so waiting for it would let every queued validation time out as well. A
hang costs one `validation.timeout` (default 5 minutes); once a server is up a validation takes well under a second,
so a shorter timeout (e.g. `validation.timeout: 1m`) surfaces it sooner. The servers listen on
`127.0.0.1` only, the server's console output goes to the log at DEBUG (`[validator server R4] ...`), and they
are stopped when the application ends (`POST /stop`, then process termination; a shutdown hook covers crashes of
the runner).

### Attach mode

`mode: attach` uses a validator server that **is already running** – `validator_cli.jar server <port> -version 4.0 -ig …`,
started by a person or a container next to the runner (a slim runner image, [CI integration](wiki/ci-integration.md)).
It speaks the protocol of server mode (`POST /validateResource`) and **never starts, stops or restarts** the server: no
jar, no process, no fallback.

```yaml
testrunner:
  validation:
    mode: attach
    attach:
      url: http://localhost:8082
      fhir-version: R4                         # what the server was started with (-version)
      igs: [hl7.at.fhir.core.r4#2.0.0]         # what it was started with (-ig), as in suites[n].igs
```

A running server cannot be asked for its version and IGs, so the configuration **declares** them, and the validator is used
only for what it declares:

| A validation for … | Result |
|---|---|
| a TestScript or resource of another FHIR version | `error`: *Not validated: the validator at … is for FHIR R4, there is no validator for FHIR R5* |
| a suite with an IG (or a profiles folder, by its absolute path) the declaration lacks | `error`: *Not validated: the validator at … does not declare the IG …* – never a validation against fewer definitions than the suite has |
| a profile the server does not know | the server answers HTTP 500: `error`, as in server mode |
| a server that is gone or does not answer within `validation.timeout` | `error` naming the URL; the server is not touched |
| a suite whose IGs the server declares, and the version | validated, as in server mode |

An IG is declared as the suite writes it: a package id with version as written (`hl7.at.fhir.core.r4#2.0.0`; for a package suite
every IG the runner passes, i.e. the package and its resolved dependencies), a folder or file by its path (compared as absolute
paths). The declaration is trusted: a profile the validator turns out not to know is an `error` from the validator, never a pass.

The URL is checked before the run starts, like the jar: if nothing answers there, the run does not start (exit code 2) and the
message names `testrunner.validation.attach.url`. Only a host on this machine is accepted unless
`attach.allow-remote: true`, because the TestScripts, fixtures and responses that are validated are sent to it.
`validation.timeout` limits a validation, up to the last byte of the answer; the server handles one request at a time, so parallel TestScripts queue.

### Validator processes and the package cache

Both modes read and write `~/.fhir/packages`, and the validator's cache locking does not hold across processes. On an
**empty** cache, validator processes that start at the same time and all install the same package (`hl7.fhir.r4.core`
and the terminology packages) fail each other: all but one die after a few seconds with
`NoSuchFileException: …#4.0.1.lock -> …lock-deletion` and exit code 1, and the validation is an `error` ("produced no
result"). Server mode is not immune: servers for several suites start together.

The runner prevents it with `PackageCacheGate`:

* The first validation of each **FHIR version × profiles folder × IGs** runs alone. In server mode that includes
  starting the server; in process mode it is the first process. The other validations of that configuration wait for
  it and then run in parallel; once it has succeeded they never wait again.
* First validations of different configurations run one after the other too, because they share packages (an R4 and
  an R5 suite share the terminology packages). That costs one validator start (5–15 s) per additional configuration,
  once per run, also on a warm cache.
* If the first validation throws (nothing was validated), the configuration stays cold and the next validation
  runs alone again, so a failure never lets the others race on a half-filled cache. A validation that returns, valid
  or not, warms it.
* A server validator and its process fallback share one gate.
* The log says it once per configuration at INFO (`The first validation for FHIR 4.0 … runs alone`), which explains
  why parallel TestScripts seem to wait at the start of the first run.

The gate lives in one runner. Two runner or validator processes started separately on an empty cache (for example
two CI jobs sharing a home folder, or the IG Publisher) can still race: validate once first.

## A green run must prove that validation ran

The PoC's notes start with: *"profile validation can fail silently in ways that look like a passing test suite"*.
The design answers each silent path explicitly:

| Silent-pass path in the PoC | Here |
|---|---|
| Validator could not start → empty stdout → parsed as success | The result is read from the OperationOutcome written with `-output`. No file ⇒ `ValidatorUnavailableException` ⇒ assertion `error`, with exit code and the tail of the validator output in the message |
| `--novalidator` → assertion silently passed | `validateProfileId` is reported as **warning** ("Profile validation is disabled, … was not checked") in log, JUnit `system-out` and summary |
| Warnings lost on green runs (only parsed after `*FAILURE*`) | All issues are read from the OperationOutcome; warnings are logged at DEBUG |
| Validator crashed half-way / timed out | Timeout (`testrunner.validation.timeout`) ⇒ `error` |
| Validator server down or crashed (server mode) | Fallback to a process per validation (with warning), or `error` if `server.fallback-to-process=false` – never a pass |
| Validator answers without saying anything: an OperationOutcome without issues, a Bundle without entries, an issue without a severity | `error`: a validator that found nothing says "All OK", so such an answer does not show that anything was validated |
| Missing profile id | `error` naming the declared ids, not `fail` |

### The negative control

A validator that passes everything looks exactly like one that works; only a resource that **must** be rejected
proves the difference. `config/negative-control.yml` runs
`testdata/r4/Test_Scripts/TestScript-testscript-patient-create-negative-at-core.json`.
**This TestScript is expected to FAIL.**

While porting it turned out that the PoC's negative control had stopped working: the AT Core R4 profile 2.1.0 in
`Profiles/` no longer has `min = 1` on `Patient.name` and `Patient.gender`, so the fixture (which omitted both) was
valid – a silent pass of exactly the kind the control is meant to catch. The fixture now violates a cardinality the
current profile does enforce:

| Fixture `Patient-HL7ATCorePatientNonConformantTestExample` | Result (validator 7.0.2 and 6.10.4, measured) |
|---|---|
| Base FHIR R4, `meta.profile` removed | 0 errors – the server accepts it |
| AT Core Patient 2.1.0 | 1 error: `Patient.identifier:socialSecurityNumber: max allowed = 1, but found 2` |

It is still a cardinality rule, not a terminology rule (terminology is off by default, `-tx n/a`).
**The FSH source of this TestScript and fixture must be changed accordingly** if they are ever ported to the IG
(see VALIDATION-NOTES.md of the PoC, section 9.3).

### Tests

* `ValidatorCliProfileValidatorTest` and `EndToEndIT` use `FakeValidatorJar` (`testrunner-test-support`): a jar
  started with `java -jar` like the real validator, that writes OperationOutcomes (valid, invalid, or none at all to
  simulate a broken validator). This tests process handling, arguments and `-output` parsing without the 200 MB jar.
  The jar contains only a manifest; it runs the test class `FakeValidator` of `testrunner-test-support` from the
  test class path ([ADR-0009](adr/0009-testing.md)).
* `ValidatorAttachedProfileValidatorTest` runs the fake validator as a server that somebody else started
  (`FakeValidatorServer` of `testrunner-test-support`): validation, never stopping it (not even when closed), another FHIR
  version and a missing IG as *not validated*, a gone or hanging server, the checks of the configuration.
  `EndToEndIT.negativeControlFailsWithAnAttachedValidator` runs the negative control through the Spring application.
* `ValidatorServerProfileValidatorTest` runs the fake validator as a server process: one server per version and
  folder, shared by parallel validations, crash and start-up failures with and without fallback, start-up timeout,
  stop on close. `EndToEndIT.serverModeValidatesWithOneServerAndStopsItWithTheApplication` does the same through the
  Spring application.
* `RealValidatorIT` runs the AT Core R4 suite including the negative control with the real validator, once per mode
  (server without fallback). It is opt-in:
  ```sh
  VALIDATOR_JAR=/path/to/validator_cli.jar mvn verify
  ```
  Verified with validator 6.10.4 and 7.0.2: create and update pass, the negative control fails with the
  socialSecurityNumber error, in both modes. Timings: [ADR-0011](adr/0011-validator-server-mode.md).
  The published image with the `-validator` suffix carries the validator 7.0.2 (`VALIDATOR_JAR` is set), so a pipeline
  needs no download ([CI integration](wiki/ci-integration.md)).
  CI runs it on every pull request, on every push to `main` and every night with the pinned validator 7.0.2 (job
  `real-validator` of `.github/workflows/build.yml`), so a negative control that stops failing is noticed before the
  change is merged, not at the next manual run.

## Validation in the workbench

The [workbench](wiki/modules/testrunner-workbench.md) validates with the same adapters and the same request as a run – the resource, its FHIR
version, the profile, the suite's `Profiles/` folder and its IGs as `name#version` – and says it in four states: *validating* (while it waits),
`valid`, `invalid` (with the issues and their line) and **not validated** with the reason – no validator for this version, none that was started
with the suite's IGs, an IG of the suite that cannot be resolved, a profile that no IG of the suite defines, unreachable. A TestScript or fixture
that the validator calls invalid is not saved; one that was not validated is saved and says so. The workbench holds attached validators
(`workbench.yml`) and, if `workbench.validation.validator-jar` is set, the managed one; before a validator is trusted, its **negative control**
(`POST /validators/{id}/check`) must show that it reports a TestScript without `name` and `status`
([ADR-0035](adr/0035-validating-testscripts-with-a-local-validator.md), [ADR-0038](adr/0038-fixture-management-in-the-workbench.md)).

## What is not validated

* **Terminology** with the default `terminology-server: n/a`. Set it to `https://tx.fhir.org/r4` (or an
  Austrian terminology server) to check codes; expect slower and network-dependent runs.
* **Local profile drift** (PoC notes, section 6): the `Profiles/` folders are hand-maintained copies. Prefer the
  published package in the suite's `igs` (`hl7.at.fhir.core.r4#<version>`) once it defines the canonical URLs the
  TestScripts use (see [Where the profiles come from](#where-the-profiles-come-from)); confirm the version first, it
  changes what every profile assertion means.
