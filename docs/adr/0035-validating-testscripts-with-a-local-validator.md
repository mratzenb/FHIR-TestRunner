# ADR-0035: Validating TestScripts against a local validator – managed or attached, by version, never a silent pass

**Status: proposed; attach mode (P0) and the validators of the workbench (P2) implemented 2026-12** (2026-12-05, revised 2026-12-07). Part of the [workbench vision](0028-workbench-vision-and-scope.md). Extends
[ADR-0006](0006-validator-cli.md) and [ADR-0011](0011-validator-server-mode.md); works with the IGs of
[ADR-0036](0036-implementation-guides-and-profiles-in-the-workbench.md).

## Context
Before a run, the runner validates every TestScript against the base specification of its version
(`validation.validate-test-scripts`, `TestRunner.validateTestScript`: `ProfileValidator.validate(ValidationRequest(original
body, version, no profile, suite's profiles folder and IGs))`). The validators are **managed by the runner**: one process per
validation, or a long-running server on a free port of `127.0.0.1` per FHIR version, profiles folder and IGs, started lazily
and stopped with the application. A server is started for one version and one set of IGs (`-version`, `-ig`, `-tx` are
arguments of the start), takes 5–7 s to start and about 1 GB.

For authoring the workbench needs fast feedback while a person types, and before a generated draft enters a suite. And people
often **already run a validator**: `validator_cli.jar server <port>` with their IGs loaded, kept warm for hours. Starting
another one next to it costs memory and start-up time for nothing: 5–7 s with a warm package cache, minutes on a cold one.

The rule that holds for all of it is the one of [ADR-0006](0006-validator-cli.md): a validation that did not happen is never a
pass.

## Decision
* **What is validated**: the TestScript's text, against the base specification of its version, through the existing
  `ProfileValidator` port with the request the runner builds. The workbench and a run therefore agree on what *valid* means. The
  same port, with the same request, validates **a fixture or a response against a profile**: the request then names the profile
  and carries the **IGs of the suite** (`profilesDir`, `igs` – [ADR-0036](0036-implementation-guides-and-profiles-in-the-workbench.md)),
  as in a run. A profile for TestScripts themselves can be added later with the same port.
* **Validator profiles in the workspace** ([ADR-0032](0032-workspace-and-server-configuration.md)), each for **one FHIR
  version**. They hold **no IGs**: the IGs come from the suite a validation is for, as in the runner.
  * **Managed** – what exists: `PROCESS` or `SERVER` mode, started by the workbench from the configured jar, with the
    jar, JVM arguments, terminology server and locale of `validation.*`. The workbench may start and stop it from the UI and
    stops it at exit. A managed server is bound to **one version × profiles folder × IGs**: adding an IG to a suite, or changing
    its version, means another server (5–7 s, about 1 GB), which the UI announces before it starts.
  * **Attached** (new) – a validator server that is already running: `validation.mode: ATTACH` with
    `validation.attach.url` (default only loopback; another host needs an explicit setting). The adapter
    `ValidatorAttachedProfileValidator` in `validation-cli` speaks the protocol the managed server adapter speaks
    (`POST /validateResource`) and **never starts or stops** the server. Version, IGs and terminology server were fixed when
    the user started it, so the profile **declares the version and the IGs it was started with**
    (`validation.attach.igs`, entries as in a suite's `igs`), and is used only for TestScripts of that version and for suites
    **whose IGs it declares**. For another version the answer is *not validated: no validator for R5*; for a suite with an IG
    the validator does not declare, *not validated: the attached validator does not declare IG x* – never a validation against
    fewer definitions than the suite has. The declaration is trusted, so a profile the validator turns out not to know is an
    `error` from the validator, never a pass.
  * A public validation service is **not supported**: it would send the author's content to a third party
    ([ADR-0031](0031-workbench-security.md)). If it is ever added it is an explicit, labelled opt-in.
* **Routing by version and IGs**: the workbench asks for the validator of the TestScript's version and, for a profile, of the suite's
  IGs; with several profiles that fit, the author picks the preferred one; if none fits and a managed validator is enabled, it
  is used. A router implements `ProfileValidator` over them, so the services and the runner see one port.
* **Four states, shown as such**: `valid`, `invalid` (with the issues), `not validated` (with the reason: no validator for this
  version, **no validator that has the suite's IGs**, **a profile no IG of the suite defines**, unreachable, disabled, timed out) and
  `validating`. *Not validated* is never shown, counted or saved as *valid*, and
  a failed or unreachable validator is never turned into a pass (`ValidatorUnavailableException`, as in
  [ADR-0006](0006-validator-cli.md)). What saving allows is in [ADR-0034](0034-authoring-testscripts-add-edit-generate.md).
* **A validator proves it validates.** *Check* on a validator profile sends two small TestScripts of its version: a valid one
  that must come back valid, and one without a required element that must come back *invalid* – the negative control of
  [ADR-0006](0006-validator-cli.md), for an attached validator the only way to know what it really is. Only then it is *ready*.
  That proves the base specification; what it proves for the **profiles of an IG** is not decided here (open point): until it is, a
  profile validation is shown as *validated against IG x*, not as *proven*.
* **Issues are placed**: severity, message, expression and, where the OperationOutcome has them, `line` and `col`
  (`operationoutcome-issue-line`, `-col`), so the editor can mark the text.
* **Timing**: validation of a draft starts when the author stops typing or saves, one request per validator at a time (a
  server handles one at a time), the earlier one dropped when a newer text arrives, `validation.timeout` as the limit. The
  first validation of a managed engine key runs alone as in [ADR-0006](0006-validator-cli.md) (`PackageCacheGate`).
* **Runs**: `ATTACH` is a mode of the runner, not only of the workbench: `testrunner.validation.mode=attach` lets a CLI or CI run
  use a validator service next to it instead of starting the jar in the same container. The configuration check
  (`ProfileValidator.configurationProblems`) names `validation.attach.url` when it is missing or not reachable, exit code 2 as
  for the jar.

## Alternatives
* *Managed validators only* – a second validator beside the one already running, about a gigabyte and its start-up time, and
  the IGs the person already loaded are not used.
* *IGs as part of a validator profile* – the runner binds IGs to suites, not to a validator; a validator profile with IGs would
  have to be one per suite and version, and two suites with two IG versions could not share a profile.
* *Attach to a validator and trust that it validates* – a server on the wrong port, or one that answers `200` to anything, would
  turn every TestScript valid. The negative control exists for that.
* *The version per request on an attached server* – the validator server fixes it at start; asking it for another version would
  give answers of the wrong version.
* *HAPI's validator in the workbench process* – a second validator with other results than the HL7 one the runner uses
  ([ADR-0006](0006-validator-cli.md)).
* *validator.fhir.org* – not local, and the content leaves the machine.

## Consequences
* `ValidatorMode` gets `ATTACH`, `ValidationConfig` a `validation.attach` section (`url`, and the `igs` the validator was started
  with), `ProfileValidators.create` a branch; the
  configuration documentation, the validation skill and ADR-0006/0011 get an update note.
* CI gains an option: a slim runner image and a validator container beside it, attached by URL.
* The attach adapter is tested against `FakeValidator` in server mode (it already answers `POST /validateResource`) and, in the
  [lab](0027-server-lab-module.md), against the real validator when `VALIDATOR_JAR` is set.
* Open points: whether a running validator server reports its version and IGs (then *declared* becomes *checked*); how the UI starts a
  managed server for a version that has none; releasing the managed server of an IG combination no suite uses any more (today a
  server lives until the application ends, so changing IGs several times in one session keeps several servers –
  [ADR-0036](0036-implementation-guides-and-profiles-in-the-workbench.md)); a negative control for the profiles of an IG, for
  example a resource of the profile's type that lacks an element the profile requires.

## Update 2026-12: attach mode (P0)
`validation.mode=attach` exists; the workbench's validator profiles of P1 use the same adapter.

* **Configuration** (`ValidationConfig.attach`, `AttachConfig`): `validation.attach.url`, `validation.attach.fhir-version` (the version
  the server was started with, which the ADR left unnamed), `validation.attach.igs` and `validation.attach.allow-remote` (default
  `false`: only a loopback host – `localhost`, `127.0.0.1`, `[::1]` – is accepted, because TestScripts, fixtures and responses are
  sent to it). No `validator-jar` is needed.
* **`ValidatorAttachedProfileValidator`** (`validation-cli`) speaks the protocol of the managed server through `ValidatorHttp`, shared
  with `ValidatorServer`, and never starts, stops or restarts anything; closing it closes only its HTTP client.
* **Routing is a refusal, not a fallback**: another FHIR version, or an IG of the suite that is not declared, throws
  `ValidatorUnavailableException` – the assertion is an `error` that says *Not validated: …* – without sending anything. The suite's
  profiles folder counts as an IG (by its absolute path, if it is a folder, as for a validator the runner starts); IGs compare as
  package ids as written, folders and files as absolute normalised paths; a server that declares more than the suite needs is used.
  For a package suite the runner passes the package and its resolved dependencies, so all of them have to be declared.
* **Before the run**: `configurationProblems()` names `testrunner.validation.attach.url` when it is missing, not http(s), on another
  machine without `allow-remote`, or when nothing accepts a connection there (2 s), and names `attach.fhir-version` when it is
  missing – exit code 2 as for the jar. `ProfileValidators.problems` (the start-up warning) says the same.
* **Not in P0**: the negative control of a validator profile (*Check* in the workbench) and the router over several validators; they
  belong to the workbench's `Validators` service (P1/P2).
* **Tests**: `ValidatorAttachedProfileValidatorTest` against the new `FakeValidatorServer` of `testrunner-test-support` (a server that
  is already running, which the adapter must not stop); `EndToEndIT` runs the negative control through the application, once with the
  profiles folder declared (it fails as it must) and once without (an `error`, nothing validated). Against the real validator:
  not run yet (`RealValidatorIT` covers the managed modes).

## Update 2026-12: P2 – the validators of the workbench
`Validators` (`workbench.validate`), the page *Validators*, `POST …/testscripts/validate`, `POST /explore/exchanges/{id}/validate` and the validation of fixtures and drafts.
As decided, with these details and simplifications:

* **What is a validator profile.** The workspace holds **attached** validators only (`validators` of `workbench.yml`: id, name, `mode: attach`, one FHIR version, url, the IGs it
  was started with, `allowRemote`, note); a non-loopback URL is refused unless `allowRemote` says so, visibly. The **managed** validator is *one* for every FHIR version, made from the
  settings (`workbench.validation.*`, a jar) – listed as `managed`, built in, never changed here – and exists only if a jar is configured; the ADR's per-version managed profiles in the
  workspace are not needed (the managed server is already one per version × IGs) and not built.
* **Routing** (`Validators.validate`): the attached validators of the request's FHIR version in list order, then the managed one; each is asked through the core's `ProfileValidator`
  and **its own refusal** – the attach adapter says *not validated: …does not declare the IG x* – is the reason shown, so the router copies no rule and never validates against fewer
  definitions. The author can name the validator. One request at a time per validator.
* **The request is a run's:** `ValidationRequest(resource, version, profile, the suite's Profiles folder, the IGs)`, the IGs as **`name#version found`** (a moving `2.1.x` is what it was
  resolved to, which is in the shared package cache, and what ADR-0032 says a run records) or the absolute path of a folder or file; the suite's `Profiles/` folder is read as an IG too
  (it is how a profile in a local copy counts as defined). The suite's IGs are resolved once per 30 s (`Suites.use`) so typing does not resolve them at every pause.
* **Three states and the reason**, `valid`, `invalid` (with the issues) and `not-validated` (no validator for this version, none that has the suite's IGs, **an IG of the suite that
  cannot be resolved**, **a profile no IG of the suite defines** – a profile of `http://hl7.org/fhir/` is left to the validator –, unreachable, disabled); the fourth state, *validating*, is the
  UI's. `ValidationResult.Issue` has `line` and `col` (`operationoutcome-issue-line`, `-col`), read by the adapters, and an editor marks the line.
* **The negative control** (`POST /validators/{id}/check`): a TestScript with `url`, `name` and `status` must come back valid and one without `name` and `status` must come back invalid,
  for the validator's version, or for every version that has a module for the managed one (a validator is started for each). A validator that is valid for both is *not ready* and
  the message says it validates nothing. For the profiles of an IG nothing is proven yet (open point stays): a profile validation is shown as validated against the IGs.
* **Tests:** `ValidatorsTest` (routing, refusals, IGs, the control) with a stub of the validators; `ValidatorsAttachTest` through the real attach adapter against the fake validator server
  that is already running – never started or stopped by the workbench –, including the negative control catching a validator that never says invalid.
