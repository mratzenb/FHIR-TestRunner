# ADR-0032: Workspace and server configuration – files, a section the workbench owns, references instead of secrets

**Status: accepted**, implemented 2026-12 but for the import and export of a runner configuration (written 2026-12-05, revised 2026-12-07). Part of the [workbench vision](0028-workbench-vision-and-scope.md).

## Context
The UI must let a person configure the servers to test against, pick suites, choose a validator and run. The runner's
configuration is one immutable `RunConfiguration` bound from `testrunner.*` ([ADR-0003](0003-configuration.md)): a default
`fhir-server`, per-suite `fhir-server`, `fhir-servers` by destination index ([ADR-0019](0019-several-servers.md)), `validation`,
`reporting`, `execution`. People keep that configuration in YAML files in their project, next to the suites, under version
control, often with comments. The binder ignores unknown properties, so a file can carry more than the runner reads (the executable
warns about unknown ones below `testrunner`).

A UI that edits those files would rewrite them and lose the comments and the order; a UI with a database of its own would
make a run reproducible only inside the UI. Servers also have things a run configuration has not: a name, the FHIR version, a
note, the last check. And servers have secrets.

The same holds for **IGs and profiles**: a suite carries `profiles-dir` and `igs`, but the runner has no name, note or check for
them, and more IGs will be added by the tester at the time of testing
([ADR-0036](0036-implementation-guides-and-profiles-in-the-workbench.md)). They need a place in the workspace that is not code.

## Decision
* **A workspace is a folder**, given at start (`--workspace=<dir>`, default the working directory). The suites are folders in
  or outside it, stored as paths relative to the workspace where they are inside. The workspace is the place the workbench
  writes – and, only by resolving packages as a run does, the package cache of the runner ([ADR-0031](0031-workbench-security.md)).
* **The workbench owns one file, `<workspace>/.workbench/workbench.yml`**, and never rewrites a configuration file a person
  wrote. It holds the server profiles, the **IG entries and the IGs bound to each suite**
  ([ADR-0036](0036-implementation-guides-and-profiles-in-the-workbench.md)), the validator profiles
  ([ADR-0035](0035-validating-testscripts-with-a-local-validator.md)), the suites in use, the selection and the options of the last
  run, and what the UI remembers (including the last options and seed of a generator,
  [ADR-0037](0037-external-generators.md)). It is plain YAML, meant to be read and committed or ignored, as the team likes.
  The part that matters for what is tested against looks like this (names illustrative):

  ```yaml
  igs:
    - id: at-core-r4
      name: AT Core R4
      source: {package: "hl7.at.fhir.core.r4#2.0.0"}   # or {path: Profiles}, a folder or a file
      fhirVersion: R4
  suites:
    - name: at-core-r4
      path: testdata/r4
      fhirVersion: R4
      igs: [at-core-r4]            # ids of the entries above, in this order
      server: local-hapi
  ```
* **A server profile** has: `id`, `name`, `baseUrl`, `headers`, `oauth2`, `fhirVersion` (detected by *Check*, may be set by
  hand; [ADR-0033](0033-fhir-version-and-testscript-encoder.md)), `note`. *Check* sends `GET [base]/metadata` and shows the
  FHIR version, the software, the resource types and the profiles the server declares – set against the IGs of the suites that
  use it, as information ([ADR-0036](0036-implementation-guides-and-profiles-in-the-workbench.md)) – and warns when the version
  differs from the suites that use the server.
* **An IG entry** has: `id`, `name`, `source` (a package id with its version, a folder or a file), `fhirVersion` (taken from a
  package, declared for a folder or a file), `note`. *Check* resolves it as a run would. The entry is **not** tied to a server:
  what a server enforces is the server's configuration. A suite lists the entries it uses; two suites may list the same IG, or two
  versions of it.
* **Credentials are references, not values.** A header value or a client secret is either a plain value for what is not secret
  (`Accept-Language`), an **environment variable reference** (`${FHIR_TOKEN}`, resolved when a run is built, as Spring does for
  the CLI configuration), or **asked for at the start of the run and kept in memory only**. Nothing secret is written to
  `workbench.yml`, to the effective configuration, to a log or to an API response. The list of names that count as secret is
  `reporting.redact-headers` plus the OAuth2 secret.
* **Every run writes the configuration it ran with**, as `run_<timestamp>/effective-config.yml`: the `testrunner.*` tree built
  from the profiles chosen (default `fhir-server`, suites with their own server, `fhir-servers` for several destinations,
  `validation`, `reporting`), with references where the profile had references. **The IGs of a suite become its `igs` and
  `profiles-dir`, written with the version found** (`2.1.x` → `2.1.3`, a comment says what it was resolved from; for `#current`
  the build date, [ADR-0018](0018-package-resolution.md)), so the file explains a run after the registry moved on. Any run of
  the workbench can be repeated by
  `java -jar testrunner-app.jar --config=run_…/effective-config.yml` with the same environment variables. That file, not the
  UI, is the reproducible record.
* **Importing is reading**: the workbench can read an existing runner configuration (`--config` file) and offer its servers,
  suites and the `igs` and `profiles-dir` of each suite as profiles and IG entries; it does not write back to it. *Export* writes a
  new runner configuration from the profiles for a person who wants to run the same from a pipeline.
* **The configuration of a run is built at its start** from the profiles, as an immutable `RunConfiguration`
  ([ADR-0003](0003-configuration.md)); problems come from `RunConfiguration.problems()` and are shown before anything starts,
  as exit code 2 is on the command line – including an IG that cannot be resolved.
* **One configuration for what is global to the process** – the port, the token, the workspace, the location of
  `validator_cli.jar`, the package registry and cache, and the settings of each generator adapter (the path of a command, the URL
  of a service; `workbench.generators.<id>.*`) – comes from Spring Boot properties (`workbench.*`) like everything else at the
  edge ([ADR-0002](0002-spring-boot-at-the-edge.md)).

## Alternatives
* *Edit the runner's YAML in place* – loses comments and ordering; a UI that rewrites a team's file is a UI the team stops
  using. Reading it is enough.
* *One combined file the CLI and the UI share* – the CLI would ignore the UI's section (the binder allows it), but the UI
  would still have to rewrite the file to save a server. The effective configuration of a run gives the sharing without the
  rewriting.
* *A database (SQLite, H2)* – state that cannot be reviewed or versioned, a new dependency, and a run that can only be
  explained from inside the tool.
* *The browser's local storage* – not visible to the CLI, lost with the browser, and the wrong place for anything near a secret.
* *Store secrets in the workspace, encrypted* – a key to manage and a false sense of safety; references to the environment or a
  secret store are what pipelines use already.
* *IGs as a global setting of the workbench, or as a property of a server profile* – the runner binds IGs to suites; a global
  list says nothing about which suite needs which version, and a server does not determine what a TestScript is validated against.
* *Copy a package's StructureDefinitions into the workspace when an IG is added* – copies drift; the entry keeps the package id and
  version, and the cache holds the verified package. A folder is possible as an entry, as the runner allows it.

## Consequences
* Two kinds of configuration files: those people write (read by the workbench), and `workbench.yml` (written by it). The
  documentation says which is which.
* A run started from the UI needs the environment variables its profiles name, and the IGs its suites name resolved; the UI says
  which are missing, and which package it would download, before it starts.
* `effective-config.yml` makes a run self-describing; it is also useful to the CLI alone, so it may be offered there later.
* Open points: where to keep secrets entered "for this run" when a run is long (memory only, cleared at the end); whether
  `workbench.yml` should be git-ignored by default (`.workbench/` is in the workspace, a `.gitignore` entry is offered, not
  written).

## Update 2026-12: P1 – the workspace, servers, IG entries and suites
`<workspace>/.workbench/workbench.yml` exists as in the example above (`servers`, `igs`, `suites`): read afresh for every operation,
written atomically, sections it does not know kept, an entry rewritten from the workbench's records (comments and unknown fields of an
entry are not kept – the file is the workbench's). A broken file is a `workspace-invalid` problem that names it.

* **A server profile** has `id`, `name`, `baseUrl` (`http`/`https`, no credentials, no query), `headers`, `oauth2`, `fhirVersion`,
  `note` and **`lastCheck`** (when, reachable, the version, one line). *Check* fills the version if the profile has none and warns
  if it differs; deleting a server that a suite uses is a `conflict`. A header named in `workbench.redact-headers` and the OAuth2
  client secret must be a reference (`${NAME}`, a header with an authentication scheme first); a token is fetched once and kept in
  memory while the profile stays as it is.
* **An IG entry** is a package (`example.ig#2.1.x`) or a path; a relative path is below the workspace, an absolute one is read, never
  written. **A suite** has a folder, `fhirVersion` (`AUTO`, `R4`, `R5`), the ids of its IGs in order and its server; the ids must exist,
  an IG may be listed once, an entry that a suite uses cannot be deleted. An id may be left empty when an entry is created: it is made
  from the name (`my-hapi`, `my-hapi-2`).
* **Not yet:** importing a runner configuration, `effective-config.yml` and secrets "asked for at the start of a run" (P3, where a
  run is built from the profiles), export. (`effective-config.yml` and the secrets are P3 now, see the update below.)

## Update 2026-12: P3 – a run is built from the profiles, and writes what it ran with
* **`RunConfigurations` builds the configuration** of a run from the chosen suites and the server: the suite's folder, its FHIR version, its IGs as `Suites.use` resolved them (`name#version` found, or an absolute path), the server
  profile with its references resolved, the workbench's HTTP, package and redaction settings, the options of the request, and `reporting.output-dir = <workspace>/runs` with every format. The server is written as one writes
  a configuration: if every suite uses one server (or the request names one) it is `fhir-server`, else each suite that differs has its own. Everything that keeps the run from starting is a **problem before anything starts**, in
  the words of the workbench: no suite chosen, a suite without a folder or `Test_Scripts`, an IG that cannot be resolved (a run validates against all the suite's IGs or none), AUTO with IGs, a suite without a server, an
  environment variable that is not set; then those of `RunConfiguration.problems()` that these words do not already say, and what the runner itself refuses at its start. `POST /runs/preview` shows them without starting.
* **`effective-config.yml`** is written into the folder of every run, `run_<time>` and `check_<time>`, when the runner has started it. It is the `testrunner.*` tree of the run's `RunConfiguration` – `fhir-server`, `suites` with
  `base-dir`, `fhir-version` and `igs`, `http`, `execution`, `validation`, `reporting`, `select`, `packages` – with credentials as references (`${NAME}`) and a comment per IG that says what the entry asked for and what it
  resolved to (a moving `#current` or `#dev` is said to be moving; the package cache holds the build the run used). It is written by a small YAML writer that quotes every string, so text of any origin is a value and never structure, and
  rendered from a configuration built with every variable left as a reference. A test binds the file with Spring's `Binder` to a `RunConfiguration` and finds the one the run ran with, `problems()` empty
  (`RunsApiTest.theConfigurationARunRanWithIsOneTheCommandLineBindsToTheSame`): `java -jar testrunner-app.jar --config=effective-config.yml`, with the same environment variables, repeats the run (add `--check` for a check).
  The validators of the workbench are routed per request ([ADR-0035](0035-validating-testscripts-with-a-local-validator.md)), which one configuration cannot say: the file describes the managed validator, else the first attached
  one, and a comment lists the others.
* **Secrets for one run** (`StartRun.secrets`): the preview names the environment variables that a profile refers to and that are not set; the form asks for them, the value wins over the environment for this run, lives in the
  configuration of that run, and is written nowhere – not to `workbench.yml`, not to the effective configuration, not to the log, not in an answer ([ADR-0031](0031-workbench-security.md)). The open point of where to keep them is
  settled: in the request, for the one run, nowhere else; the next run asks again.
* **Not yet:** importing a runner configuration, export, and the selection and options of the last run in `workbench.yml` (the form starts empty).


## Update 2026-12: P4 – servers by destination
`Suite.fhirServers` (`fhirServers` in `workbench.yml`: destination index 1–20 → name of a profile) is validated when a suite is saved (the server must exist), counts as a use of that server (delete says so), and `RunConfigurations` hands it to
`SuiteConfig.fhirServers`. `effective-config.yml` writes `fhir-servers` with quoted keys, so the command line repeats the run ([ADR-0019](0019-several-servers.md)). With a mapping the preview names, for each
suite, the servers by destination; destinations of a selected TestScript that nobody maps are a warning, and a run-wide server does not replace a mapping.
