---
name: testrunner-configuration
description: Configuration of the FHIR TestScript Runner (TestRunnerOnJava) – every testrunner.* property with its default, the immutable RunConfiguration record tree, how Spring Boot binds it, the dev configs, using the runner as a library, and replacing or adding beans of the Spring auto-configuration. Use when adding or changing a setting, writing a YAML configuration, wiring the runner in code or another Spring app, or touching testrunner-spring-boot-autoconfigure / testrunner-app.
---

# Configuration (ADR-0002, ADR-0003, `docs/configuration.md`)

Read when the task needs it: [every property with its default and the code behind it](references/properties.md), also those
of the workbench (`workbench.*`).

`core.config.RunConfiguration` – a tree of immutable records – is the **only** input of `TestRunner.run`:
`fhirServer: FhirServerConfig`, `suites: List<SuiteConfig>`, `http: HttpConfig`, `execution: ExecutionConfig`,
`validation: ValidationConfig` (+ `ServerModeConfig server`, `AttachConfig attach`, `ValidatorMode mode`),
`reporting: ReportingConfig`, `packages: PackagesConfig`, `select: SelectConfig` (8 components; `withSuites`). Defaults are
applied in the **canonical constructors** (null ⇒ default; `@Nullable` parameters, `@Nonnull` components, ADR-0017), so
binding, code and tests share them. `FhirServerConfig.base()` is an `Optional<String>`. `problems()` lists everything that
blocks a run, all at once (exit code 2); durations and URLs go through `ValueProblems`. A configuration that keeps Spring
from starting (missing file, wrong type) is exit code 2 too: `TestRunnerApplication.run`, everything before
`ApplicationStartedEvent`. Unknown `testrunner.*` properties: `app.UnknownProperties` (command line ⇒ refused, exit code 2;
file/environment ⇒ warning), derived from the binder, so a new record component is known by itself; a property read elsewhere
in the app goes into `RunCommand.PROPERTIES`. A new short option: `TestRunnerApplication.translate` (anything it does not
know is refused).

## Sources and dev configurations

Sources, highest first: command line → system properties → env vars (`TESTRUNNER_FHIRSERVER_BASEURL`) → `--config` file →
`testrunner-app/src/main/resources/application.yml`. CLI shortcuts (`TestRunnerApplication`): `--config=<file>` =
`--spring.config.additional-location=file:<file>`, `--novalidator` = `--testrunner.validation.enabled=false`, `--check` =
`--testrunner.mode=check`, `--list` = `--testrunner.mode=list`, `--testscript=<glob>` / `--test=<glob>` (repeatable or
comma-separated; `--opt value` too) = `--testrunner.select.test-scripts[i]=…` / `--testrunner.select.tests[i]=…` (indexed,
collected over all options). Console logging is ordinary Spring Boot (`logging.level.*`).

Dev configs in `config/`: `dev-r4.yml`, `dev-r5.yml`, `dev-all.yml` (samples + r4 + r5 + several-servers, parallelism 4, R5
on `:8081`, second R4 for destination 2 on `:8082`), `negative-control.yml` (expected FAIL). All take
`validator-jar: ${VALIDATOR_JAR:validator_cli.jar}`, `mode: server`, `output-dir: target/testrunner-results`.

## Adding a setting

1. Record component in the right `*Config` record, as a **boxed** type (`Integer`, `Boolean`, `Duration`, …) so that
   absent means null, + default in its canonical constructor (null ⇒ default). The config records have an explicit
   canonical constructor (ADR-0017): the parameter is `@Nullable`, the component `@Nonnull` if it has a default
   (`@Nullable` if "not set" stays null, like `execution.timeout`), plus `this.x = x;` at its end.
2. If it can be wrong: a check in `RunConfiguration.problems()` naming the property path (`testrunner.x.y`).
3. Use it where needed – components get their part of the configuration, never a global.
4. Binding works automatically (Binder, relaxed names). Test it in `TestRunnerAutoConfigurationTest`
   (`bindsTheExternalizedProperties`) and the default in `RunConfigurationTest`.
5. Document in `docs/configuration.md` (reference YAML; PoC mapping table if relevant) and in
   [properties](references/properties.md).

Constructors with all components are positional – adding a component changes every `new XxxConfig(...)` call (tests,
`Harness`, docs examples); prefer factories like `ValidationConfig.enabled(jar)`, `withMode`, `withServer`, `withAttach`,
`SuiteConfig.of`, `SuiteConfig.withFhirServers`, `FhirServerConfig.of`, `HttpConfig.defaults()`, `PackagesConfig.cache(dir)`.
`SuiteConfig` has 12 components (last: `fhirServers`); keep a **single** public constructor on config records – Spring's
binder needs it.

## Spring wiring (`testrunner-spring-boot-autoconfigure`)

`TestRunnerAutoConfiguration` binds with `Binder.get(env).bind("testrunner", RunConfiguration.class)` (no
`@ConfigurationProperties`, the record stays framework-free) and defines every bean `@ConditionalOnMissingBean`.
`ValidatorCliAutoConfiguration` (before it, `@ConditionalOnClass(ProfileValidators)`) provides the `ProfileValidator`;
Spring closes it (stops validator servers). Registered in
`META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports`.

| Bean | Default | Replace / add to … |
|---|---|---|
| `RunConfiguration` | bound from `testrunner.*` | build it in code |
| `HttpTransport` | `JdkHttpTransport` (closed with context) | proxy, mTLS, token schemes beyond `oauth2` |
| `ProfileValidator` | by `validation.mode` (process, server, attach) | another validator (e.g. in-process) |
| `FhirVersionSupport` (list) | `ServiceLoader` modules | override a version |
| `ReportWriter` (list) | junit, summary, json, testreport, html | add a format; select via `reporting.formats` |
| `RunListener` (list) | `RunLogFileListener` (only with Logback) | events, metrics; gets `RunInfo` |
| `Clock` | system | fixed time in tests |
| `TestRunner` | wired from the above | wire yourself |

`testrunner-app`: `TestRunnerApplication` (main, argument shortcuts, `web-application-type: none`), `RunCommand`
(`ApplicationRunner` + `ExitCodeGenerator` + `ApplicationListener<ContextClosedEvent>`, conditional on
`run-on-startup`; `testrunner.mode` run / check / list – `@Autowired` public constructor, a package-private one takes
the `PrintStream` for `--list`; runs with a `RunControl` and on context close – Ctrl-C/SIGTERM, before beans are
destroyed – `stop(control, shutdownGrace)`: cancel, `awaitFinished`, else `reportNow`), `ValidatorCheck` (start-up
warning).

## Library use (no Spring)

`TestScriptInspector` (`engine`) tells what a run would say about a TestScript without a run:
`new TestScriptInspector(versions).inspect(Body, pinnedVersionOrNull, exampleFolders)` ⇒ `Inspection` (problems, warnings,
fixtures with their files, uses).

```java
RunConfiguration configuration = new RunConfiguration(FhirServerConfig.of("http://localhost:8080/fhir"),
        List.of(SuiteConfig.of(Path.of("testdata/r4"), "R4")), null, ExecutionConfig.parallel(4),
        ValidationConfig.enabled(Path.of("validator_cli.jar")).withMode(ValidatorMode.SERVER), null, null, null);
ProfileValidator validator = ProfileValidators.create(configuration.validation());
try {
    RunResult result = TestRunners.create(configuration.http(), validator).run(configuration);
} finally {
    if (validator instanceof AutoCloseable closeable) closeable.close();   // stops validator servers
}
```
