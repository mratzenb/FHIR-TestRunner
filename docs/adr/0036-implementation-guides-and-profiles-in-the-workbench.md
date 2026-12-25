# ADR-0036: IGs and profiles in the workbench – added by the tester at test time, bound to suites, never built in

**Status: accepted**, implemented 2026-12 (written 2026-12-07). Part of the [workbench vision](0028-workbench-vision-and-scope.md). Builds on
[ADR-0018](0018-package-resolution.md) and [ADR-0011](0011-validator-server-mode.md); answers an open point of
[ADR-0035](0035-validating-testscripts-with-a-local-validator.md).

## Context
The AT Core profiles are in this repository **for testing the runner**: `testdata/r4/Profiles` and `testdata/r5/Profiles` are
hand-maintained copies, and the [lab](0027-server-lab-module.md) installs them into its HAPI servers. They are not a property of
the runner, and must not become one of the workbench. More IGs and profiles will be tested later, and they will be added **by the
person testing, at the time of testing** – not by a release of the runner, an image or the workbench.

The runner already treats an IG as data of a suite, not of the program:
* `suites[n].profiles-dir` and `suites[n].igs` (a package id with a version – `#2.0.0`, `#2.1.x`, `#current`, `#dev` – a folder
  or a file), or a suite that *is* a package (`package-id`), resolved with its dependencies, verified and put into the shared
  cache `~/.fhir/packages` ([ADR-0018](0018-package-resolution.md));
* a validator is bound to **one FHIR version × profiles folder × list of IGs** (`EngineKey`); suites with the same triple share
  a server, and a suite with another IG gets another server ([ADR-0011](0011-validator-server-mode.md));
* the canonical URL a TestScript names must be the one the IG defines. [validation.md](../validation.md#where-the-profiles-come-from)
  documents the case every author meets first: the AT Core TestScripts use `https://fhir.hl7.at/core/r4/…`, the published
  package `hl7.at.fhir.core.r4#2.0.0` defines `http://hl7.at/fhir/HL7ATCoreProfiles/4.0.1/…`; the validator then finds nothing and the
  assertion is an `error`.

The workbench ADRs 0028–0035 touch IGs only in passing (the validator's IGs are "fixed at start", an open point of 0035; "suites
in use" in 0032). Nothing lets a person see which IGs a suite is validated against, add one, or learn **why** a profile is
unknown. Profiles matter in three places that must not be mixed up: (1) the **runner's validator** (`validateProfileId`, a
fixture, a TestScript), (2) the **server under test**, which has to know a profile to enforce it, (3) **authoring**, where a
generated TestScript or fixture claims a profile.

## Decision
* **An IG is configuration of the workbench, never code.** The workbench ships no IG, no default profile and no list of them in
  Java or in the UI. AT Core stays the test data of the runner and the lab. A fresh workspace has no IG; a suite that needs none
  works as before. Nothing in the services may name a canonical URL, a package id or a folder of AT Core (a test checks it: the
  tests run with a second, small IG of their own, so that a hidden dependency on AT Core fails).
* **An IG entry** is a record in `workbench.yml` ([ADR-0032](0032-workspace-and-server-configuration.md)): `id`, `name`,
  `source`, `fhirVersion`, `note`. The sources are the forms the runner resolves already; nothing new is invented:

  | Source | Example | What the workbench does |
  |---|---|---|
  | package | `hl7.at.fhir.core.r4#2.1.x`, `#current`, `#dev` | resolves it as a run does ([ADR-0018](0018-package-resolution.md)): the cache first, else the configured registry; dependencies transitively; released packages verified against the registry's checksum |
  | folder | `Profiles/` | read as it is; labelled **local copy** with the drift warning of [validation.md](../validation.md#what-is-not-validated); no version, so no reproducibility beyond git |
  | file | one StructureDefinition | the same, for a single definition |

  A **URL as a source is not offered** in v1: the validator can load one, but a URL typed into a UI is an outbound request to a
  place nobody configured ([ADR-0031](0031-workbench-security.md)). Packages come from `packages.registry` and
  `packages.ci-build` only.
* **IGs are bound to suites**, as in the runner: a suite names the IG entries it uses; they become `suites[n].igs` and
  `profiles-dir` of the run configuration ([ADR-0032](0032-workspace-and-server-configuration.md)). Two suites may use two versions
  of one IG, an IG may serve several suites, and a suite read from a package is its own IG, shown as such and not editable.
* **Adding an IG is a checked, visible step**, like adding a TestScript ([ADR-0034](0034-authoring-testscripts-add-edit-generate.md)).
  *Check* resolves it exactly as a run would – through one core API ([ADR-0029](0029-workbench-modules-and-layering.md)), not a
  copy of `PackageSuites` – and shows:
  * the resolved version (`2.1.x` → `2.1.3`), where it came from (cache, registry, CI build), whether the checksum was verified
    or **absent** (CI builds, a few old packages; the runner only warns, the UI says it), and its dependencies;
  * its FHIR version(s) against the suite's pin, the server's version and the validator's ([ADR-0033](0033-fhir-version-and-testscript-encoder.md));
  * **the profiles it defines**: canonical URL, name, type, kind, derivation – from the package's `.index.json` where it has one,
    else by reading the files (JSON; what cannot be indexed is listed as *not indexed*, never dropped);
  * problems: not resolvable (named, with the package that needs it), no StructureDefinition at all, the same canonical URL in two
    IGs of one suite (ambiguous), a FHIR version that does not fit.
  An IG that cannot be resolved is shown and keeps the suite from running, as the runner does with exit code 2; it is never skipped.
* **Profile coverage is a check of authoring**, not a surprise of the run. The workbench knows what the IGs of a suite define and
  what a TestScript names (`TestScript.profile`, the profiles `validateProfileId` refers to). *Check* of
  [ADR-0034](0034-authoring-testscripts-add-edit-generate.md) reports a profile that **no IG of the suite defines** – and, if another
  IG of the workspace defines a profile with the same name or a similar canonical, says so (the 2.0.0/2.1.0 case above). It does
  not rewrite the URL: that would silently change what is tested. The engine's behaviour is unchanged.
* **The validator follows the suite's IGs.** A validator profile of [ADR-0035](0035-validating-testscripts-with-a-local-validator.md)
  carries no IGs; the request carries the suite's (`ValidationRequest.profilesDir` and `igs`), so the workbench and a run agree on
  what *valid against this profile* means. The same port validates a response in the explorer and a fixture in authoring against
  a profile **picked from the IGs of the suite**.
* **The server under test is not configured by the workbench.** Installing a profile into a server is the operator's job, and a tester
  does not change a server by ticking an IG; the lab does it by compose, for the lab. The workbench *shows* the relation: *Check* of a
  server lists the profiles it declares (`CapabilityStatement.rest.resource.profile`, `supportedProfile`, `implementationGuide`)
  next to the IGs of the suites that use it – "declared, no IG defines it" and "an IG defines it, not declared" – as information,
  never as a block (the lab found HAPI R5 listing the specification's own profiles as `supportedProfile`).
* **Terminology is said, not implied.** An IG with ValueSets and bindings is checked only as far as the validator's terminology
  server allows (`validation.terminology-server`, default `n/a`). The IG view says what is not checked, as the runner's
  documentation does.
* **Reproducibility.** A reference that moves (`#current`, `#dev`, `2.1.x`) is shown as moving. The effective configuration of a run
  ([ADR-0032](0032-workspace-and-server-configuration.md)) records the version found (and for `#current` the build date of
  ADR-0018) as a comment, so a run can be explained after the registry moved on.
* **Cost is visible.** A change of an IG of a suite is a new validator key: a managed validator server starts (5–7 s, about 1 GB,
  the first validation alone on a cold cache, [ADR-0011](0011-validator-server-mode.md)). The UI says "starts a validator for R4
  with 2 IGs" before it does it.
* **Phases** ([ADR-0028](0028-workbench-vision-and-scope.md)): the core API in P0; the entries, *Check*, the list of profiles, the
  binding to suites and the server comparison in P1, because they are configuration like servers; coverage and validation of
  fixtures in P2; the effective configuration in P3 (done, see the update at the end).

## Alternatives
* *AT Core as the built-in default* – a test convenience becomes a product assumption, the next IG is second class, and the 2.0.0/2.1.0
  difference shows that even AT Core is not one thing.
* *One global list of IGs for the workbench* – the runner binds IGs to suites because suites differ in IG version and FHIR version; a
  global list would need a mapping back, and would name the wrong validator key.
* *Install the IGs into the server under test* – servers differ (HAPI's package installer, others), a request validation may refuse
  the definitions ([ADR-0027](0027-server-lab-module.md) found that), and selecting an IG would change a system someone else runs.
* *Copy the profiles into each suite's `Profiles/` folder* – allowed as a **folder** source, but copies drift; the UI prefers package
  references and says so.
* *Let the validator download whatever it needs* – unverified and failing in the middle of a run ([ADR-0018](0018-package-resolution.md)).
* *Rewrite a TestScript's profile URL to the one the IG defines* – a silent change of what is tested.
* *A registry search in the UI* – more outbound calls and a second thing to secure; v1 types the id and the version.

## Consequences
* A small public API of the core for resolving and describing an IG – the logic of `PackageSuites` and an index reader (Jackson, no HAPI) –
  in a package added to the core API list on purpose ([ADR-0029](0029-workbench-modules-and-layering.md)). `PackageSuites` stays the
  one implementation; the CLI uses it as before.
* `SuiteConfig` and `ValidationConfig` stay as they are: bindings and the effective configuration are mapped onto them.
* The package cache `~/.fhir/packages` is the second place the workbench writes, only by resolving a package, with the guard
  `PackageSuites` already has against archive entries outside the package ([ADR-0031](0031-workbench-security.md) says so).
* The tests of the workbench use two IGs of different origin; the lab keeps AT Core, and may get a second small IG for the same reason.
* Open points: releasing the managed validator of a key no suite uses any more (today a server lives until the application ends, so
  several IG changes in one session keep several servers); importing a `.tgz` that is not in a registry (as a folder of the workspace,
  or into the cache); indexing XML StructureDefinitions of a folder; a negative control per IG
  ([ADR-0035](0035-validating-testscripts-with-a-local-validator.md)).

## Update 2026-12: the IG API (P0)
`core.ig` exists. `ImplementationGuides.describe(source[, baseDir])` answers with an `IgDescription`; it never throws for a problem of
the IG.

* **One implementation of resolving.** The logic of `PackageSuites` – the cache, the registry, `2.1.x`, `#current[$branch]`, `#dev`,
  the checksum, the unpacking, the dependencies – moved into `PackageResolver`, which `PackageSuites` (the suites of a run) and
  `ImplementationGuides` both use. `PackageSuites` keeps what is about suites; a run resolves exactly as before (its tests did not
  change, but for the names of the moved types). `PackageException` is `ig.PackageException` now.
* **What it says**: the source as written, its kind (package, folder, file, unknown), the version asked for and the one found, whether it
  *moves* (`2.1.x`, `current`, `dev`), the **origin** (`CACHE`: it was there; `REGISTRY` or `CI_BUILD`: downloaded now), the
  **checksum state** (`VERIFIED`; `ABSENT`: downloaded, but the registry lists none or it is a CI build; `NOT_CHECKED`: from the cache),
  the build date, the FHIR versions, the dependencies – transitively, each `RESOLVED` with its own origin and checksum, `UNRESOLVABLE` with
  the problem naming the package that needs it, or `LEFT_TO_VALIDATOR` (an npm alias, a range) – and the profiles.
* **Profiles** are the IG's own StructureDefinitions: `url`, `id`, `name`, `type`, `kind`, `derivation`, `version`, `file`. From
  `.index.json` where the package has one (the IG Publisher's index has no `name`; the definition is read for it, only its top-level
  scalars), else from the files, JSON only. What looks like a StructureDefinition and cannot be read – XML, broken JSON, no canonical URL –
  is in `notIndexed` with the reason. A folder is read to a depth of four; a file is one definition.
* **Problems of one IG**: not found, a dependency that cannot be resolved, no FHIR version, no StructureDefinition at all.
  `ImplementationGuides.suiteProblems(igs, version)` adds the ones of IGs together: an IG that cannot be used, one for another FHIR version
  than the suite's pin, and a canonical URL that two IGs define.
* **Resolving downloads** into the shared package cache, as a run does with validation on; nothing else is written. A path that exists
  wins over a package id; URLs are not a source (as decided).
* **Nothing about an IG is built in**: the tests use two IGs of their own (`example.ig`, `other.ig`), and a test scans the `ig` package
  for AT Core names. Open as decided: indexing XML, a negative control per IG, profile coverage (P2).

## Update 2026-12: P1 – entries, check, profiles, binding and the server comparison
`IgEntries` and `Suites` (`workbench.ig`, `workbench.suite`), the pages *IGs* and *Suites*. As decided, with these details:

* *Check* is `core.ig` unchanged, one `ImplementationGuides` per call (it is not thread-safe) and resolutions one after another; the
  answer (`IgCheck`) has the kind, the version found and asked for, the origin, the checksum state (`verified`, `absent`, `not-checked`),
  `moving`, the dependencies with how each resolved, the FHIR versions, the number of profiles and `notIndexed`, **problems** (what keeps
  a suite from running) and **warnings** (no checksum, a reference that moves with what it is today, a local copy that can drift, an
  entry or a suite for another FHIR version, a dependency left to the validator). `GET …/profiles` lists the profiles.
* **Binding** is `PUT /suites/{name}/igs` (or the `igs` of the suite): an IG that cannot be resolved is bound too – the suite then shows
  the problem and does not run. `GET …/igs` resolves them and adds the problems of the IGs together (another FHIR version, a canonical
  URL two of them define) and **what a run costs**, said before it starts: a managed validator for that version and that list of IGs, 5–7 s
  and about 1 GB.
* **The server comparison** is in *Check* of a server, for each suite that uses it and has IGs: *declared, no IG of the suite defines
  it* – the profiles the server declares (`rest.resource.profile`, `supportedProfile`) – and *defined by an IG, not declared*, which
  lists only profiles of resources (`kind` resource, derivation `constraint`), so that the types and extensions of an IG do not drown
  the rest. Information, never a block.
* The services and the tests name no IG; `NoParticularIgTest` (twice) scans what ships, and the tests use `example.ig` and `other.ig`.
* Profile coverage and the validation of fixtures are P2; the effective configuration of a run is P3 (done, see the update at the end).

## Update 2026-12: P2 – coverage, and what validation is told
* **Profile coverage** (`ProfileCoverage`, part of every TestScript check): for each profile a TestScript declares, `defined` (by which IG of the suite, or its profiles folder),
  `undefined` – with where a profile of **the same name or the same last part of its URL** is defined: in an IG of the suite under another URL, or in another IG of the workspace (resolved only
  when needed, one that cannot be resolved is left out) – or `no-igs` (the suite has none, so only the validator's own definitions count and nothing can be said). The message says
  that a run would make `validateProfileId` an error and that **the URL is not changed for you**. An undefined profile does not keep the file out.
* **What the validator is told** is one resolution that validation, coverage and generation share: `IgEntries.use` → `UsedIg` (what to load, the folder, the profiles, the problems), kept for
  30 s per suite by `Suites.use`. A generator is given the same IGs as locations ([ADR-0037](0037-external-generators.md)). An IG that cannot be resolved stops a validation (*not validated*) and a
  generation (`ig-unresolvable`): never fewer definitions than the suite has.
* **Fixtures are validated against the profiles they claim** with these IGs ([ADR-0038](0038-fixture-management-in-the-workbench.md)).

## Update 2026-12: P3 – the IGs of every run
A run uses the suite's IGs as `Suites.use` resolves them – one resolution for validation, profile coverage, generation and now the run – and **writes what it used**: `suites[n].igs` of the effective configuration holds
`name#version` with the version *found* (`2.1.x` became `2.1.3`) or an absolute path, with a comment per IG – `# IG entry 'at-core', asked as hl7.at.fhir.core.r4#2.1.x, resolved to hl7.at.fhir.core.r4#2.1.3` – and a moving
reference (`#current`, `#dev`) says so, because the package cache, not the file, holds the build. So the file explains a run after the registry has moved on, and repeats it from a command line. A run **does not start** with an IG that
cannot be resolved, with IGs of another FHIR version than the suite's, with a canonical URL two IGs define, or on a suite that is AUTO but uses IGs – each is a problem of the preview ([ADR-0032](0032-workspace-and-server-configuration.md)),
and the preview says what the validator costs (`Suites.igs`: "5–7 s, about 1 GB, the first validation on a cold cache runs alone") before anything starts. `RunsTest.theIgsOfASuiteAreInTheConfigurationWithTheVersionFoundAndWhatTheyWereAskedAs`
pins it with an IG of the tests' own, as `NoParticularIgTest` requires.

