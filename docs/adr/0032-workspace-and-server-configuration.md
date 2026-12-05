# ADR-0032: Workspace and server configuration – files, a section the workbench owns, references instead of secrets

**Status: proposed** (2026-12-05). Part of the [workbench vision](0028-workbench-vision-and-scope.md).

## Context
The UI must let a person configure the servers to test against, pick suites, choose a validator and run. The runner's
configuration is one immutable `RunConfiguration` bound from `testrunner.*` ([ADR-0003](0003-configuration.md)): a default
`fhir-server`, per-suite `fhir-server`, `fhir-servers` by destination index ([ADR-0019](0019-several-servers.md)), `validation`,
`reporting`, `execution`. People keep that configuration in YAML files in their project, next to the suites, under version
control, often with comments. The binder ignores unknown properties, so a file can carry more than the runner reads.

A UI that edits those files would rewrite them and lose the comments and the order; a UI with a database of its own would
make a run reproducible only inside the UI. Servers also have things a run configuration has not: a name, the FHIR version, a
note, the last check. And servers have secrets.

## Decision
* **A workspace is a folder**, given at start (`--workspace=<dir>`, default the working directory). The suites are folders in
  or outside it, stored as paths relative to the workspace where they are inside. The workspace is the only place the
  workbench writes ([ADR-0031](0031-workbench-security.md)).
* **The workbench owns one file, `<workspace>/.workbench/workbench.yml`**, and never rewrites a configuration file a person
  wrote. It holds the server profiles, the validator profiles ([ADR-0035](0035-validating-testscripts-with-a-local-validator.md)),
  the suites in use, the selection and the options of the last run, and what the UI remembers. It is plain YAML, meant to be
  read and committed or ignored, as the team likes.
* **A server profile** has: `id`, `name`, `baseUrl`, `headers`, `oauth2`, `fhirVersion` (detected by *Check*, may be set by
  hand; [ADR-0033](0033-fhir-version-and-testscript-encoder.md)), `note`. *Check* sends `GET [base]/metadata` and shows the
  FHIR version, the software and the resource types, and warns when the version differs from the suites that use the server.
* **Credentials are references, not values.** A header value or a client secret is either a plain value for what is not secret
  (`Accept-Language`), an **environment variable reference** (`${FHIR_TOKEN}`, resolved when a run is built, as Spring does for
  the CLI configuration), or **asked for at the start of the run and kept in memory only**. Nothing secret is written to
  `workbench.yml`, to the effective configuration, to a log or to an API response. The list of names that count as secret is
  `reporting.redact-headers` plus the OAuth2 secret.
* **Every run writes the configuration it ran with**, as `run_<timestamp>/effective-config.yml`: the `testrunner.*` tree built
  from the profiles chosen (default `fhir-server`, suites with their own server, `fhir-servers` for several destinations,
  `validation`, `reporting`), with references where the profile had references. Any run of the workbench can be repeated by
  `java -jar testrunner-app.jar --config=run_…/effective-config.yml` with the same environment variables. That file, not the
  UI, is the reproducible record.
* **Importing is reading**: the workbench can read an existing runner configuration (`--config` file) and offer its servers
  and suites as profiles; it does not write back to it. *Export* writes a new runner configuration from the profiles for a
  person who wants to run the same from a pipeline.
* **The configuration of a run is built at its start** from the profiles, as an immutable `RunConfiguration`
  ([ADR-0003](0003-configuration.md)); problems come from `RunConfiguration.problems()` and are shown before anything starts,
  as exit code 2 is on the command line.
* **One configuration for what is global to the process** – the port, the token, the workspace, the location of
  `validator_cli.jar` – comes from Spring Boot properties (`workbench.*`) like everything else at the edge
  ([ADR-0002](0002-spring-boot-at-the-edge.md)).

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

## Consequences
* Two kinds of configuration files: those people write (read by the workbench), and `workbench.yml` (written by it). The
  documentation says which is which.
* A run started from the UI needs the environment variables its profiles name; the UI says which are missing before it starts.
* `effective-config.yml` makes a run self-describing; it is also useful to the CLI alone, so it may be offered there later.
* Open points: where to keep secrets entered "for this run" when a run is long (memory only, cleared at the end); whether
  `workbench.yml` should be git-ignored by default (`.workbench/` is in the workspace, a `.gitignore` entry is offered, not
  written).
