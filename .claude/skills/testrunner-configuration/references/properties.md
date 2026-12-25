# All properties with the code behind them

Prefix `testrunner`, relaxed binding, durations `90s`, `2m` or `PT1M`. For users: `docs/configuration.md`.

```yaml
testrunner:
  fhir-server: {base-url: , headers: {}}     # no base-url ⇒ every TestScript skipped
    oauth2: {token-url: , client-id: , client-secret: , scope: , client-authentication: basic}
                                             # OAuth2Config: client credentials grant; core http.AccessTokens (one per
                                             # config per run in RunContext, renewed ≤30 s before expires_in);
                                             # FhirHttpClient adds Bearer unless the request sets Authorization;
                                             # problems(): 3 required fields, not with headers.Authorization
  suites:                                    # at least one required
    - name:                                  # default: folder name of base-dir
      base-dir:                              # required
      fhir-version: AUTO                     # AUTO | R4 | R5 | R6 | 4.0 | 5.0.0 …
      test-scripts-dir: Test_Scripts
      example-instances-dir: Example_Instances
      profiles-dir: Profiles                 # passed to the validator as -ig
      igs: []                                # further -ig of this suite (package ids, folders, files); needs a
                                             # pinned fhir-version (problems()), see testrunner-validation
      include: ["*.json", "*.xml"]           # globs relative to test-scripts-dir
      fhir-server: {base-url: }              # optional own server per suite (own headers/oauth2)
      fhir-servers:                          # Map<Integer, FhirServerConfig> by TestScript.destination index (ADR-0019);
                                             # quote the keys: Spring's YAML loader throws on a numeric one
        "1": {base-url: }                    # required for every index of a TestScript with several destinations
        "2": {base-url: , headers: {}, oauth2: }   # (no fallback); a one-destination TestScript uses its index's entry
                                             # if any, else fhir-server; problems(): index ≥ 1, base-url set
      parallel: true                         # false: TestScripts one after the other, before the parallel ones
      package-id:                            # instead of base-dir: name#version of a FHIR package (PackageSuites,
                                             # ADR-0018): 2.1.0 | 2.1.x | current | current$<branch> | dev;
                                             # a pinned fhir-version is checked by problems() as for folders
  http: {connect-timeout: 10s, request-timeout: 60s, follow-redirects: true}   # request-timeout: whole exchange incl. body
  execution: {parallelism: 1, rewrite-references: autocreate}   # parallelism ≥ 1; rewrite-references none |
                                             # autocreate | all (ReferenceRewriting, runner-specific, ADR-0012)
    timeout:                                 # Duration, whole run; default null = none (ADR-0013, RunControl)
    test-script-timeout:                     # Duration, each TestScript; default none; both must be > 0 (problems())
    fail-fast: false                         # after the first fail/error no further TestScript starts
  validation:
    enabled: true
    mode: server                             # server (default) | process | attach (a validator that already runs)
    validator-jar:                           # required when enabled, not in mode attach (the app's application.yml: validator_cli.jar)
    java-executable:                         # default: the runner's java
    jvm-arguments: []
    terminology-server: n/a
    locale: en
    timeout: 5m
    validate-test-scripts: true              # (validation.igs moved to suites[n].igs; the old key fails the start)
    extra-arguments: []
    server: {startup-timeout: 5m, fallback-to-process: true}
    attach: {url: , fhir-version: , igs: [], allow-remote: false}   # mode attach only, AttachConfig: url of a running
                                             # validator server (never started/stopped by the runner), the FHIR version and
                                             # IGs it was started with – used only for those, else "Not validated" (error);
                                             # url must be a loopback host unless allow-remote; checked before the run starts
  reporting:
    output-dir: testrunner-results           # run folder output-dir/run_<timestamp>/
    formats: [junit, summary]                # record default; also json, testreport, html (report.html);
                                             # the app's application.yml sets all five
    communication-log: true
    redact-headers: [Authorization, Proxy-Authorization, Cookie, Set-Cookie]   # masked in communication log; [] = none
    log-file: true
    log-file-level: DEBUG                    # TRACE|DEBUG|INFO|WARN|ERROR
  packages:                                  # PackagesConfig(cacheDir, registry, ciBuild); PackagesConfig.cache(dir)
    cache-dir: ~/.fhir/packages              # shared with validator / IG Publisher / SUSHI
    registry: https://packages.fhir.org      # releases; verified against <registry>/<name> dist.shasum (SHA-1)
    ci-build: https://build.fhir.org         # #current: ig/qas.json, ig/<org>/<repo>[/branches/<b>]/package.tgz
                                             # proxy/TLS: JVM system properties (no setting of its own), timeouts
                                             # from http.*
  select:                                    # SelectConfig, default all (ADR-0014); engine: core.engine.Selection
    test-scripts: []                         # globs (* ? case-insensitive, whole text) on file name ± extension,
                                             # TestScript.name or url; empty entry ⇒ problems()
    tests: []                                # globs on test names; setup/teardown always run; deselected tests are
                                             # left out (not skip), a TestScript without a selected test too
  run-on-startup: true                       # app only (RunCommand); false = wire without running
  mode: run                                  # app only (RunCommand.Mode, Binder): run | check (--check: load +
                                             # check, send nothing, TestRunner.check, ADR-0014) | list (--list:
                                             # TestRunner.list, printed to stdout by RunCommand.list, writes nothing)
  exit-on-skip: all                          # app only (RunCommand.ExitOnSkip, bound via Binder): all | any | never
  shutdown-grace: 30s                        # app only (RunCommand, Binder): wait on Ctrl-C/SIGTERM before reportNow
```

## `workbench.*` (`testrunner-workbench-web`)

Bound by `WorkbenchProperties` (a record, `@ConfigurationProperties("workbench")`), not by `testrunner.*`: `workspace`
(`--workspace=<dir>`), `token`, `allow-remote`, `allowed-hosts`, `packages.{cache-dir,registry,ci-build}`,
`http.{connect-timeout,request-timeout}`, `redact-headers`,
`evaluation.{timeout,threads,max-values,max-characters,max-body-shown}`,
`validation.{validator-jar,mode,java-executable,jvm-arguments,terminology-server,locale,timeout,enabled}` (the **managed
validator** of the workbench; none without a jar), `generation.{timeout,max-artifacts,max-artifact-characters}`,
`generators.<id>.*` (a map handed to the generator once; `enabled=true` turns on a non-local one); plus Boot's
`server.address` (default `127.0.0.1`, anything else refused unless `allow-remote` + a token) and `server.port` (`8100`).
Servers, IG entries, suites, attached validators and fixture expectations are **not** properties: they are in the workspace's
`.workbench/workbench.yml` (skill `testrunner-workbench`). Reference: `docs/configuration.md#workbench`.
