# POM conventions (ADR-0010)

* Two profiles in the root POM, both only switches for opt-in tests: `e2e` sets `workbench.e2e=true` (the browser tests,
  ADR-0039); `full` sets it and also gives failsafe `VALIDATOR_JAR=${validator.jar}` (default
  `${session.executionRootDirectory}/validator_cli.jar`) with an enforcer rule `requireFilesExist` that stops the build at
  the start if the jar is missing – so `RealValidatorIT` is run, never silently skipped. Do not set `VALIDATOR_JAR`
  unconditionally in failsafe: it would override the environment CI uses.
* Third-party versions come from two imported BOMs whose versions are properties in the root POM:
  `spring-boot.version` (Jackson, SLF4J, Logback, JUnit, AssertJ, Jetty, JsonPath) and `hapi-fhir.version`. Artefacts
  outside them (`hapi-fhir-caching-caffeine`, `archunit-junit5`) are managed once in the parent with a property.
* Plugin versions are properties too. **Module POMs declare no versions.**
* Coverage (JaCoCo, `jacoco-maven-plugin.version`): `prepare-agent` in every module (root `<build><plugins>`, only
  `at.hl7.testing.runner.*` instrumented; it sets `argLine` for surefire and failsafe – a module that sets its own
  `argLine` must append `@{argLine}`), `report-aggregate` in `testrunner-app` at `verify` →
  `testrunner-app/target/site/jacoco-aggregate/index.html` (+ `jacoco.xml`, `jacoco.csv`). Report only, no gate.
  `report-aggregate` covers only **direct** dependencies of the app, which is why the app POM names `testrunner-core`
  and `testrunner-fhir-hapi` itself; a new module must be a direct dependency of the app too.
* SBOM (CycloneDX, `cyclonedx-maven-plugin.version`): `makeBom` in `testrunner-app` at `package` →
  `testrunner-app/target/bom.json`/`bom.xml`, runtime libraries only (`includeTestScope=false`). Skipped in offline
  mode (`-o`): "Goal makeBom requires online mode".
* Licenses (ADR-0020): the root POM's `<resources>` put the root `LICENSE` into `META-INF/` of every jar (the testrunner-app
  POM repeats the resource list: a child's `<resources>` replace the parent's). `testrunner-app` writes
  `target/classes/META-INF/THIRD-PARTY-NOTICES.txt` at `generate-resources` (`license-maven-plugin:add-third-party`, template
  `src/license/third-party-notices.ftl`, `licenseMerges` for the license names, `failOnMissing`) and copies
  `src/license/licenses/*.txt` (Apache-2.0, EPL-2.0, Unicode-3.0) to `META-INF/licenses/`. Spring Boot keeps `META-INF/` at
  the root of the exec jar. The Dockerfile copies `LICENSE`, the notices and `licenses/` from `target/classes/META-INF` to
  `/licenses` (`.dockerignore` lets them in); the validator image adds `/licenses/HL7-VALIDATOR.txt`. In CI the `image` job
  builds from the `exec-jar` artifact, so the `jar` job must upload these files with the jar (same root
  `testrunner-app/target`). `ci/smoke-test-image.sh` and the `jar` job of `image.yml` check them. A library whose POM names a
  license differently needs a `licenseMerge`; the plugin is in the Dependabot group `maven-plugins` (`org.codehaus.mojo:*`).
* Imported BOMs manage dependencies only, never plugins: every plugin version is a property in the root POM, even if
  the Spring Boot BOM's own `pluginManagement` names it (CycloneDX does; it does not reach importers).
* Compiler: `release 25`, `-parameters`, `-Xlint:all,-processing,-serial`, `--limit-modules java.se`,
  `failOnWarning` (`-Werror`: any warning fails the build; fix it, or `@SuppressWarnings` with a reason).
* Project modules are in the parent's `dependencyManagement`. `testrunner-test-support` is there with
  `<type>test-jar</type><classifier>tests</classifier>`; a module uses it as

  ```xml
  <dependency>
      <groupId>${project.groupId}</groupId>
      <artifactId>testrunner-test-support</artifactId>
      <type>test-jar</type>
      <classifier>tests</classifier>
      <scope>test</scope>
  </dependency>
  ```

  Any other scope fails the enforcer (`bannedDependencies`). Its main jar is empty on purpose (Maven needs a main
  artefact; the "JAR will be empty" warning is expected).
* A new module: add it to `<modules>` and to `dependencyManagement`; if it is a FHIR version, also as dependency of
  `testrunner-app` (see `testrunner-fhir-versions`).
* The front end: `frontend-maven-plugin.version`, `node.version`, `node.download.root`, `npm.registry` and `frontend.skip`
  are properties of the root POM; the module `testrunner-workbench-ui` binds the plugin's executions (`install-node`,
  `npm-ci`, `npm-typecheck`, `npm-lint`, `npm-build` at `compile`, `npm-test`, `npm-sbom` at `prepare-package`).
  `testrunner-workbench-web` is the second executable jar (`…-exec.jar`, notices, `bom.json`, its own `report-aggregate`); it
  names `testrunner-core`, `testrunner-workbench`, `testrunner-workbench-generator-api` and `testrunner-validation-cli` as
  direct dependencies for that report. Dependabot has an `npm` entry for the UI; the Node version is the one thing it cannot
  raise.
