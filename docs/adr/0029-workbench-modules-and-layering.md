# ADR-0029: Workbench modules and layering

**Status: accepted**, implemented 2026-12 (written 2026-12-05, revised 2026-12-07). Part of the [workbench vision](0028-workbench-vision-and-scope.md).

## Context
The workbench needs logic (servers, requests, evaluation, authoring, runs), an HTTP edge and a front end. The rules of the
build apply to it as to the rest: dependencies point towards the core ([ADR-0001](0001-hexagonal-modules.md)), Spring Boot lives
at the edge ([ADR-0002](0002-spring-boot-at-the-edge.md)), the public API declares where null is allowed
([ADR-0017](0017-nullness.md)), the build is Maven ([ADR-0010](0010-build.md); the front end adds Node to one module, below), and what ships carries its license
([ADR-0020](0020-published-images.md)). `ArchitectureTest` checks the boundaries, but only for the classes on the class path of
`testrunner-app`; the workbench modules are not on it.

## Decision
Three new modules, each with one reason to change, and optional **adapter modules** for other projects' generators:

| Module | Package | Holds | Depends on |
|---|---|---|---|
| `testrunner-workbench` | `workbench.{server,ig,explore,author,generate,validate,run,workspace}` | the use cases as services and immutable result types; the generator SPI; **no Spring, no HTTP** | core, `validation-cli` (the factory of validators); the version modules are found at run time, as everywhere |
| `testrunner-workbench-web` | `workbench.web` | REST controllers, server-sent events, the security filter, error mapping, the auto-configuration of the workbench beans, `main` and the executable jar | workbench, `testrunner-spring-boot-autoconfigure` (the beans of the runner it can reuse), the version modules and the front end at run time |
| `testrunner-workbench-ui` | – (an **npm project**: `package.json`, a committed `package-lock.json`, `src/`) | the front end – TypeScript, **Lit** web components and **CodeMirror 6**, bundled by Vite – built by Maven (`frontend-maven-plugin`) into `META-INF/resources/` of the module's jar, which Spring Boot serves; **no Java** | nothing; its contract is the API of [ADR-0030](0030-workbench-api-and-live-events.md) |
| `testrunner-workbench-generator-<name>` (optional, one per library) | `workbench.generator.<name>` | the **adapter** of one external generator library ([ADR-0037](0037-external-generators.md)): implements the generator SPI, maps the library's types to artifacts; the only code that knows the library | `testrunner-workbench`, the library; **nothing depends on it**; found by `ServiceLoader`, put on the class path by a build profile of the web module |

```mermaid
flowchart BT
    ui["<b>testrunner-workbench-ui</b><br/>npm project · TypeScript · Lit · CodeMirror 6"]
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

  *Implemented in P0 (2026-12):* all six additive changes above exist; the evaluation API is `core.evaluate` (the expression) and
  `engine.AssertionPreview` (the assertion, which needs the engine's package-private evaluator), the IG API is `core.ig`. Both
  packages and `AssertionPreview` are in the core API list of `ArchitectureTest`.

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
* **The front end is an npm project inside the Maven build.** Stack: **TypeScript**, **Vite** (bundler and development server),
  **Lit** (views as web components), **CodeMirror 6** (the editor for TestScripts and fixtures: JSON and XML, markers placed from
  the `line` and `col` of the validator's issues, [ADR-0034](0034-authoring-testscripts-add-edit-generate.md)), **Vitest** and
  ESLint. Lit because it is standard web components, small (no framework runtime to speak of), needs no template compilation and no
  `eval` – which the CSP of [ADR-0031](0031-workbench-security.md) forbids – and the front end stays replaceable; CodeMirror because
  it is modular, has the marker API the validator issues need and can run under a strict CSP. Three things must work, as for every
  module of this build, and they are the acceptance of this decision:
  1. **A full build.** `mvn verify` builds the front end: `frontend-maven-plugin` installs the Node version pinned in a property of
     the root POM (as every version, [ADR-0010](0010-build.md)) into the module, runs `npm ci --ignore-scripts` (install scripts
     are code from the network), then type check, lint, Vitest and `vite build`, with the output in
     `target/classes/META-INF/resources/`. Nothing has to be installed beforehand and the CI job is unchanged. The download root
     of Node and the npm registry are properties, for the mirrors of ADR-0010. A property skips the front-end steps for Java-only
     work; the jar then has no UI, and the web module's tests that need it are skipped with the reason.
  2. **Dependabot.** An `npm` entry for `/testrunner-workbench-ui`, weekly like the others, on the committed `package-lock.json`;
     groups for Lit, for CodeMirror (`@codemirror/*`, `@lezer/*`) and for the build tools; a major version of Lit, CodeMirror or Vite
     is a decision of its own, like Spring Boot and HAPI. `frontend-maven-plugin` joins the group `maven-plugins`. The pinned Node
     version is the one thing Dependabot cannot raise; it is moved by hand, as Java 25 is.
  3. **An SBOM per shipped artifact**, as today. The executable jar of the web module gets its own: the Java libraries from
     `cyclonedx-maven-plugin` as for `testrunner-app` (`bom.json`), the front-end libraries from `@cyclonedx/cyclonedx-npm
     --omit dev`, so only what the bundle ships (`bom-npm.json`, `pkg:npm` identifiers that vulnerability tools match). CI uploads
     both with the SBOM of the app; merging them into one file is optional. The license notices follow the same split
     ([ADR-0020](0020-published-images.md)).
  Rules: Node and npm are used **only** in `testrunner-workbench-ui`; no other module, the CLI and the images have them. Production
  dependencies are few on purpose – a new one is a note to this ADR (what, license, why not our own code); development dependencies
  are free, and Dependabot's. The API's TypeScript types are generated from the OpenAPI document at build time, so a change of the
  contract breaks the front end's compile, not its users ([ADR-0030](0030-workbench-api-and-live-events.md)).
* **Tests**: the services with `StubVersionSupport`-style doubles and the in-memory server of `testrunner-test-support`; the
  web module with real HTTP on a random port against the same doubles; the real server through the
  [lab](0027-server-lab-module.md) (a lab test that uses the services). The IG service with `FakePackageServer` and a second,
  small IG of the tests' own; the generator contract with a `FakeGenerator` of `testrunner-test-support`
  ([ADR-0037](0037-external-generators.md)). The logic of the front end (API client, state, the mapping of validator issues to
  editor markers) with Vitest, inside `verify` as part of the module's build. A headless-browser smoke test of the whole is a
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
* *Plain HTML, CSS and ES modules, no build and no library* – the first draft of this ADR. Zero dependencies, but the editor, the
  forms generated from the option schema of a generator, the typed API client, the fixture management and the live views would
  grow into a framework of our own, with no type checking and no unit tests. Rejected once the scope of the UI was clear.
* *WebJars instead of an npm project* – the libraries arrive as Maven dependencies and the build needs no Node, but the packages
  are unbundled (an import map, which a strict CSP allows only by a hash of an inline script), there is no TypeScript or
  front-end test setup, versions lag behind npm, and the SBOM and Dependabot see `pkg:maven` identifiers, which vulnerability tools
  match to npm advisories poorly.
* *React, Vue or Svelte* – more machinery than the screens need, and some need template compilation or `eval` for a CSP; Lit's web
  components are the smallest thing that gives state, templates and encapsulation.
* *Monaco instead of CodeMirror 6* – several megabytes, web workers and inline styles that fight a strict CSP, and its language
  services (a JSON schema) have nothing to say about a TestScript that the validator does not.
* *The npm project outside Maven, with the built files committed* – built files in git drift from the sources, and nothing would
  prove in CI that they are current.

## Consequences
* Twelve modules instead of nine; three entries in `dependencyManagement`, three in `<modules>`. Each external generator adds
  one more, optional.
* The architecture test of the workbench is a second one; both must name the same core API list (one constant, shared through
  the test-jar of `testrunner-test-support` or repeated with a comment). The IG API adds a package to that list on purpose.
* The core API grows in six small, additive steps; every one is tested in the core and by the workbench that uses it.
* A change to the API of [ADR-0030](0030-workbench-api-and-live-events.md) touches the web module and the front end together;
  the OpenAPI document is the place where they meet.
* **A Node toolchain in a Java build**, confined to one module: a second dependency tree (the lockfile, Dependabot, an SBOM and
  notices of its own), a first build that needs the network for Node and the npm registry, and a build that takes longer by the
  install and the bundle (cached in CI). The module that nothing else depends on takes the cost; the CLI and the images do not.
* Open points: the **mirrors** – ADR-0010 builds through Artifactory for Maven, so an npm remote repository and a place for the Node
  distribution have to exist, and the properties above name them; where **`openapi.yaml`** lives so that the web module's contract
  test and the front end's type generation can both read it without a cycle between the two modules; how the front end is
  developed (`vite` proxies `/api`, [ADR-0031](0031-workbench-security.md) says how without loosening the server).

## Update 2026-12: P1 – the three modules
* **As decided**, with these details. `testrunner-workbench` depends on the core only (`validation-cli` joins when validators are used,
  P2), so the table above is ahead of the code by one line. Packages: `workbench` (`Workbench`, the services wired on one workspace),
  `.common` (`WorkbenchException` with a *kind* per problem type, `Identifiers`, `References`), `.workspace` (`Workspace`,
  `WorkbenchStore` and the **persisted records** – kept here so that `.server`, `.ig` and `.suite` do not depend on each other in a
  cycle), `.server`, `.ig`, `.suite`, `.explore`. The IG service is `IgEntries`, not `ImplementationGuides`, which the core's class
  of that name would hide. The package dependencies are checked for cycles.
* **`WorkbenchArchitectureTest`** is in `testrunner-workbench-web` (it sees every workbench class): the services use no Spring,
  servlet or HAPI class and only the core API; Spring MVC and servlet types only in `workbench.web`; nothing of the existing modules
  knows the workbench; controllers do not touch the core or the store; every public type declares nullness
  ([ADR-0017](0017-nullness.md)). The core API list is repeated there, with a comment, not shared – `testrunner-test-support`
  does not see the core. The explorer needed three more types in it: `FhirHttpClient`, `CommunicationLog` and `AccessTokens`
  (declared in `ArchitectureTest` of the app too).
* **`openapi.yaml`** lives in the web module (`src/main/resources/workbench/`); the front end's `npm run generate` reads it by a
  relative path, so there is no Maven cycle (the open point of this ADR). `OpenApiContractTest` checks the routes in both
  directions and every record against its schema.
* **The front end** follows this ADR: `frontend-maven-plugin` 2.0.2 installs the Node of `node.version` (root POM) into the module,
  `npm ci --ignore-scripts`, typecheck (after generating the types), lint, `vite build`, `scripts/check-dist.mjs` (no inline script, no
  `style` attribute, the nonce placeholder, no `eval`), Vitest, the SBOM; `-Dfrontend.skip=true` skips it all, `-DskipTests` the tests.
  Lit 3, CodeMirror 6, Vite 8, Vitest 5, ESLint 10; **TypeScript 5.9**, because `typescript-eslint` and `openapi-typescript` support
  nothing newer (Dependabot ignores a major). The lockfile names `https://registry.npmjs.org/` only (a lint step checks it: generated
  through a mirror it would name the mirror). Dependabot has an `npm` entry with the groups of this ADR; the CI keeps the SBOMs of the
  runner, of the workbench's Java libraries and of its npm libraries (`bom-npm.json`, in the UI jar). Behind a proxy that intercepts
  TLS the JVM may not trust `nodejs.org`: `node.download.root` takes a mirror (the open point about mirrors, answered with a property).

## Update 2026-12: P2 – the generator API module and the authoring packages
* **A fourth module, `testrunner-workbench-generator-api`**, which the table above does not have: the generator SPI of
  [ADR-0037](0037-external-generators.md) (`Generator`, `GeneratorInfo`, `GenerationRequest`, `GenerationResult`, `Artifact`,
  `GenerationContext`, `ArtifactNames`, …) is **not** in `testrunner-workbench`. *Why:* an adapter of another project's library must depend on
  the contract and on its library – not on the services, the validator adapters and the whole workbench behind them, which is what a
  dependency on `testrunner-workbench` would pull in; the contract is the one public interface that is kept stable for people outside this
  repository, so it gets a jar, a version and tests of its own; and the rule "only an adapter depends on a generator library" becomes
  checkable (`WorkbenchArchitectureTest`: the API depends on nothing of the services and on no Spring). The module depends on the core only
  (`FhirVersion`, `ContentFormat`); the version modules are test dependencies of its kit. The adapter modules of ADR-0029 depend on it, not
  on `testrunner-workbench`.
* **Its test-jar** holds the **contract test kit** `GeneratorContractTest` and the `FakeGenerator`. ADR-0037 puts the fake in
  `testrunner-test-support`, which cannot be: that module is independent of the core on purpose and the fake implements a contract of the
  workbench. Every generator – the workbench's own and each adapter – extends the kit in its own tests.
* **Packages of `testrunner-workbench`** added to P1's: `validate` (`Validators`, `ValidatorBackends`, the views), `author` (`TestScripts`,
  `TestScriptChecker`, `Fixtures`, `ProfileCoverage`, `SuiteFiles`, the views), `generate` (`Generators`, `Generations`, `Drafts`,
  `ExchangeGenerator`, `Suggestions`, the views). The order of the dependencies: `workspace` ← `ig`, `suite` ← `validate` ← `author` ←
  `generate`, and `server` ← `explore` ← `generate`; no cycles (checked). The module now depends on `testrunner-validation-cli` – as this ADR
  said it would – **for two classes only** (`ProfileValidators`, the factory of the managed validator, and `ValidatorAttachedProfileValidator`),
  which `WorkbenchArchitectureTest` enforces; everything else reaches a validator through the core's `ProfileValidator`.
* **Core additions** of P2, all additive: `engine.TestScriptInspector` (in the core API list of both architecture tests),
  `ValidationResult.Issue.line/col`, `ExampleInstanceResolver.locate/files`, `ExecutionFactory.builtInNames` (package-private).
* **Web:** nine controllers more (`Validators`, `TestScripts`, `Fixtures`, `Workspace`, `Generators`, `Generations` with server-sent events,
  `Drafts`, additions to `Explore`), the properties `workbench.validation.*`, `workbench.generation.*`, `workbench.generators.<id>.*`.

## Update 2026-12: Angular (or another framework) – considered after P2, not adopted
After P2 the front end is about 5,400 lines of TypeScript in 51 files (30 components, 21 test files with 255 tests); P3 adds live run views and P4 a structured
TestScript editor. *Would Angular be the better stack now?* Not now – and the reasons are not the one the rejection of React, Vue and Svelte above gives:

* **The CSP is not the obstacle.** That entry says some frameworks "need template compilation or `eval` for a CSP". Angular's ahead-of-time compiled output needs neither and
  supports a nonce for styles; it would work under ADR-0031. The decision rests on what it costs and what it buys.
* **Cost.** A rewrite of the views (the 30 components and their tests; the typed API client, the pure logic in `src/lib` and the contract `openapi.yaml` would carry over), a second
  toolchain next to Vite (the Angular CLI), a framework runtime in a bundle that is now small, and a major release about every six months to follow in a project whose Dependabot
  groups already treat Lit, CodeMirror and Vite majors as decisions of their own.
* **What it would buy** – dependency injection, reactive forms with validation, a router with guards, a convention for large teams – is not what is missing: the screens are forms over
  one REST API, the state of a screen is local, and the few shared things (the hash route, following a generation, "only the latest answer wins") are 20 to 120 lines each.
* **The front end stays replaceable**, which is the reason Lit was chosen: nothing outside `testrunner-workbench-ui` knows it, the contract is the API, and the end-to-end tests of
  [ADR-0039](0039-browser-tests-of-the-workbench.md) drive the pages as a person does, so they would be the safety net of a rewrite.

*Revisit* – with an ADR of its own – when one of these is true: **(a)** the structured TestScript editor of P4 needs forms with nested, dynamic and cross-field validation on several screens
and we start writing a form library; **(b)** state shared by three or more screens that today travels as properties and events needs a store; **(c)** the people who maintain the
front end know Angular (or another framework) and not Lit – a reason of its own, and a good one; **(d)** the component count has doubled and `src/lib` has grown abstractions of a framework's
kind (routing, forms, dependency injection). If it happens, do it per screen behind the same API, with the browser tests green throughout.

## Update 2026-12: P3 – the package `run`, and no module more
`workbench.run` is the package this ADR named from the start; it holds `Runs` (the service), `RunConfigurations` (the configuration of a run from the profiles of the
workspace), `EffectiveConfig` and a small `Yaml` writer, `RunFolders` (the folders of `runs/` read back), `RunViews` and the records of the API (`StartRun`, `RunOptions`,
`RunPreview`, `RunView`, `RunSummary`, `RunEvent`, …). **No module was added**, on purpose: a run needs nothing the services module does not already have, the only candidate –
the writer of `effective-config.yml` – has no second user yet (the command line may become one, [ADR-0032](0032-workspace-and-server-configuration.md)), and a module is a cost
(a POM, a place in the reports, a line in the architecture test) that pays when something changes independently.

* **Package order:** `run` uses `suite`, `server`, `ig`, `validate` and – for the shape of a raw exchange – `explore`; nothing uses `run` but `Workbench`. `WorkbenchArchitectureTest`
  (no cycles, core API only, nullness of every public type) holds without a change of its lists: a run is `TestRunner`, `RunControl`, `RunListener`, `RunInfo`, `ConfigurationException`,
  the config and report records and `HttpTransport` – all in the core API already.
* **What the application gives the services:** `Workbench.create(…, runListeners)` takes the `RunListener`s of the Spring context – among them the auto-configuration's
  `RunLogFileListener`, which writes `testrunner.log` into the run's folder – so the web module adds no listener of its own and the services stay free of Spring and Logback.
* **The front end** grows by three components and a lib (`wb-runs`, `wb-run-start`, `wb-run-detail`, `lib/runs`); the contract is `openapi.yaml` as before.


## Update 2026-12: P4 – no module more, and the revisit criteria
The generator from a CapabilityStatement (`workbench.generate`), the structured editor (`workbench.author.TestScriptStructure`) and the mapping (`workbench.suite`, `workbench.run`) are packages of
`testrunner-workbench`, for the reasons given for P3. The web module has one controller more (`StructureController`) and the architecture tests one more type each in the core API list (`ActionVocabulary`,
`FhirElement`). Of the four reasons to revisit Angular, **(a) did not happen**: the structured editor is a single component over pure functions in `src/lib`, with no form library written; the front end is
57 files and about 7,300 lines now.
