# ADR-0029: Workbench modules and layering

**Status: proposed** (2026-12-05, revised 2026-12-07). Part of the [workbench vision](0028-workbench-vision-and-scope.md).

## Context
The workbench needs logic (servers, requests, evaluation, authoring, runs), an HTTP edge and a front end. The rules of the
build apply to it as to the rest: dependencies point towards the core ([ADR-0001](0001-hexagonal-modules.md)), Spring Boot lives
at the edge ([ADR-0002](0002-spring-boot-at-the-edge.md)), the public API declares where null is allowed
([ADR-0017](0017-nullness.md)), the build is Java and Maven only ([ADR-0010](0010-build.md)), and what ships carries its license
([ADR-0020](0020-published-images.md)). `ArchitectureTest` checks the boundaries, but only for the classes on the class path of
`testrunner-app`; the workbench modules are not on it.

## Decision
Three new modules, each with one reason to change, and optional **adapter modules** for other projects' generators:

| Module | Package | Holds | Depends on |
|---|---|---|---|
| `testrunner-workbench` | `workbench.{server,ig,explore,author,generate,validate,run,workspace}` | the use cases as services and immutable result types; the generator SPI; **no Spring, no HTTP** | core, `validation-cli` (the factory of validators); the version modules are found at run time, as everywhere |
| `testrunner-workbench-web` | `workbench.web` | REST controllers, server-sent events, the security filter, error mapping, the auto-configuration of the workbench beans, `main` and the executable jar | workbench, `testrunner-spring-boot-autoconfigure` (the beans of the runner it can reuse), the version modules and the front end at run time |
| `testrunner-workbench-ui` | – (resources) | the static front end under `META-INF/resources/`, which Spring Boot serves; **no Java** | nothing; its contract is the API of [ADR-0030](0030-workbench-api-and-live-events.md) |
| `testrunner-workbench-generator-<name>` (optional, one per library) | `workbench.generator.<name>` | the **adapter** of one external generator library ([ADR-0037](0037-external-generators.md)): implements the generator SPI, maps the library's types to artifacts; the only code that knows the library | `testrunner-workbench`, the library; **nothing depends on it**; found by `ServiceLoader`, put on the class path by a build profile of the web module |

```mermaid
flowchart BT
    ui["<b>testrunner-workbench-ui</b><br/>static HTML · CSS · JS"]
    web["<b>testrunner-workbench-web</b><br/>REST · events · security · main · exec jar"] --> wb["<b>testrunner-workbench</b><br/>use cases · no Spring · no HTTP"]
    wb --> core["testrunner-core"]
    wb --> val["testrunner-validation-cli"]
    web --> auto["testrunner-spring-boot-autoconfigure"]
    web -. "run time" .-> ui
    web -. "run time" .-> ver["testrunner-fhir-r4 · -r5"]
    gen["<b>testrunner-workbench-generator-NAME</b><br/>optional adapter, one per library"] --> wb
    gen --> lib["external generator library<br/>(another project, API not known yet)"]
    web -. "run time, build profile" .-> gen
```

* **The services** are classes with constructor injection and no static state ([ADR-0004](0004-no-global-state.md)), one per
  job: `ServerProfiles`, `ImplementationGuides`, `Explorer`, `Suites`, `TestScriptStudio`, `Generators`, `Validators`, `Runs`,
  `Workspace`. They return immutable records, not core internals.
* **The web module is also the application** (executable jar `…-exec.jar`, ITs, `THIRD-PARTY-NOTICES.txt` by the same
  `license-maven-plugin` set-up as `testrunner-app`). Splitting launcher from controllers, as `autoconfigure` and `app` are
  split, waits until a second host exists.
* **Additive changes outside the new modules**, each decided in its own ADR:

  | Change | Where | ADR |
  |---|---|---|
  | an evaluation API: evaluate an `expression` or `path` as an assertion does, and say what an assertion would decide | core, a package added to the core API | [0034](0034-authoring-testscripts-add-edit-generate.md) |
  | a public lookup of the exchanges of a run (today `ExchangeFolders` is package-private) | core `report` | [0030](0030-workbench-api-and-live-events.md) |
  | `RunListener` gets `testScriptStarted` and `actionFinished`, default no-ops | core `engine` | [0030](0030-workbench-api-and-live-events.md) |
  | `FhirVersionSupport.writeTestScript` and the encoders | core `spi`, `fhir-hapi`, `fhir-r4`, `fhir-r5` | [0033](0033-fhir-version-and-testscript-encoder.md) |
  | `ValidatorMode.ATTACH` and an adapter for a validator that is already running | core `config`, `validation-cli` | [0035](0035-validating-testscripts-with-a-local-validator.md) |
  | an IG API: resolve an IG (package, folder, file) as a run does and describe it – version, dependencies, origin, checksum state, the profiles it defines; the logic of `PackageSuites` made public in a package of its own, not copied | core, a package added to the core API | [0036](0036-implementation-guides-and-profiles-in-the-workbench.md) |

* **Rules, checked by ArchUnit in `testrunner-workbench-web`** (it sees every workbench class; `ArchitectureTest` of the app
  keeps checking the rest):
  * `workbench` (the services) uses no Spring, no servlet or HTTP-server API, and no HAPI or `org.hl7.fhir` class; it uses the
    core API only, the existing list `CORE_API_PACKAGES` / `CORE_API_TYPES` plus the additions above. Using anything else means
    adding it to that list on purpose, as for the other modules.
  * Spring MVC and servlet types only in `workbench.web`; controllers call services and map; they hold no rule.
  * The public types of `workbench` and `workbench.web` declare `@Nonnull` / `@Nullable` like the other modules'
    ([ADR-0017](0017-nullness.md)), a value that may be absent is an `Optional` return value.
  * Nothing of the existing modules depends on a workbench module; `testrunner-app` and the container images of
    [ADR-0020](0020-published-images.md) gain no web dependency.
  * **Only an adapter module depends on a generator library** ([ADR-0037](0037-external-generators.md)). The workbench modules do
    not declare it, so the compiler enforces the rule; once the library's coordinates are known an enforcer `bannedDependencies`
    rule in the other workbench modules names them. No adapter is a dependency of the web module outside its build profile, and no
    existing module depends on one.
  * The workbench names **no IG**: no canonical URL, package id or folder of AT Core in `workbench` or `workbench.web`
    ([ADR-0036](0036-implementation-guides-and-profiles-in-the-workbench.md)); a test of the services runs with an IG of its own.
* **The front end has no build step**: plain HTML, CSS and ES modules, no Node or npm in the Maven build. It uses no library
  in v1; if one is needed, that is an ADR (the build step it needs, and its license in the notices).
* **Tests**: the services with `StubVersionSupport`-style doubles and the in-memory server of `testrunner-test-support`; the
  web module with real HTTP on a random port against the same doubles; the real server through the
  [lab](0027-server-lab-module.md) (a lab test that uses the services). The IG service with `FakePackageServer` and a second,
  small IG of the tests' own; the generator contract with a `FakeGenerator` of `testrunner-test-support`
  ([ADR-0037](0037-external-generators.md)). A headless-browser smoke test of the front end is a
  job of its own in CI, not part of `verify`.
* The POM of the web module names `testrunner-core` and `testrunner-workbench` as direct dependencies, because
  `report-aggregate` covers only direct dependencies ([build skill](../../.claude/skills/testrunner-build-and-run/SKILL.md)).

## Alternatives
* *One module with controllers and logic* – the logic would depend on Spring and could not be used by another front end or
  tested without a context.
* *A module per feature (explore, author, run)* – more modules without a reason to change independently: they share servers,
  workspace and versions.
* *The front end inside the web module* – the contract between front end and API would blur, and the front end could not be
  replaced (another technology, a static export) without touching Java.
* *`--serve` in `testrunner-app`* – the CLI jar and every image would carry an HTTP server and its attack surface, in
  pipelines where nobody needs it.
* *The external generator inside `testrunner-workbench`* – its types (and maybe another HAPI version) would be in the services
  that must have none, and the workbench could not be built without a library nobody can see yet.
* *A front-end framework with its own build from the start* – a Node toolchain in a Java build, a second dependency tree to
  notice and patch. Deferred until the plain front end hurts.

## Consequences
* Twelve modules instead of nine; three entries in `dependencyManagement`, three in `<modules>`. Each external generator adds
  one more, optional.
* The architecture test of the workbench is a second one; both must name the same core API list (one constant, shared through
  the test-jar of `testrunner-test-support` or repeated with a comment). The IG API adds a package to that list on purpose.
* The core API grows in six small, additive steps; every one is tested in the core and by the workbench that uses it.
* A change to the API of [ADR-0030](0030-workbench-api-and-live-events.md) touches the web module and the front end together;
  the OpenAPI document is the place where they meet.
