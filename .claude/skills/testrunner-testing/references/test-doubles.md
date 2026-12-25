# Shared test doubles (`testrunner-test-support`)

Test code in `src/test/java` (`at.hl7.testing.runner.testsupport`), shared as test-jar; dependency snippet in
`testrunner-build-and-run`. Its own dependencies (Jackson, Jetty) are in **compile** scope: Maven passes a
test-jar's compile dependencies on to its users (in their test scope), but not its test-scoped ones.
Only Java SE + Jetty: no `com.sun.net.httpserver` (the compiler rejects it).

* **`InMemoryFhirServer`** – Jetty on `127.0.0.1`, free port, base `…/fhir`. `start("4.0.1")` (version for the
  CapabilityStatement, which announces read/vread/update/delete/history/create/search-type for Patient and Organization and
  transaction/batch), `baseUrl()`, `close()` (AutoCloseable). Supports create (201 + Location/ETag), read, vread, update,
  delete, history, crude search (all values contained in the JSON, a token `system|value` split into both; `_`-params
  ignored), conditional delete, conditional update (`PUT [type]?query`: 201 no match, 200 one match, 400 other body id, 412
  several matches), `delay(Duration)` (every answer after a pause, for timeouts), `beforeAnswer(Consumer<Request>)` (a hook
  on the serving thread after the request is recorded and before it is answered – block on a latch there to put requests of
  parallel clients in a fixed order), `metadata`, batch/transaction (empty response Bundle), XML create (id rewritten, not
  stored). Hooks: `on(method, path, Answer.json(status, body))` fixes an answer (`Answer.bytes(status, contentType, byte[])`
  for a binary, e.g. a PDF); `requests()` (method, path, query, headers, body, `bytes`; `header(name)`), `requestLines()`
  (`"POST /Patient"`), `resource("Patient/1")`.
* **`FakeValidatorJar`** – `create(dir)` writes `dir/validator_cli.jar`: a manifest-only jar, `Main-Class`
  `FakeValidator`, `Class-Path` = absolute URLs of the test classes, Jetty and SLF4J (`FakeValidator` needs no
  Jackson; valid on the machine it was created on, per test run).
  The adapters start it with `java -jar` like the real one. `FakeValidator` behaviour:
  * Markers are constants of `FakeValidatorJar` (`INVALID_MARKER` = `"FAKE-VALIDATOR-INVALID"`, …); put them
    anywhere in the resource text, e.g. `"{\"resourceType\":\"Patient\",\"x\":\"" + FakeValidatorJar.INVALID_MARKER + "\"}"`.
  * process mode: writes an OperationOutcome to `-output` – one error per `INVALID_MARKER` in the file, else
    "All OK"; `SILENT_MARKER` ⇒ writes nothing, exit 1.
  * `server <port>`: `POST /validateResource[?profile=]` same outcomes; `CRASH_MARKER` ⇒ process halts;
    `HANG_MARKER` ⇒ never answers (hanging server);
    profile `UNRESOLVABLE_PROFILE` ⇒ HTTP 500; `POST /stop` ⇒ exits.
  * Settings (system property via `validation.jvm-arguments` `-DNAME=…`, or env): `FAKE_VALIDATOR_LOG=<file>`
    (one line per `process <profile>`, `start <args>`, `validate <profile> <content-type>`, `stop` – count calls; a
    start that fails via `FAKE_VALIDATOR_SERVER_FAILS` writes no `start` line), `FAKE_VALIDATOR_SERVER_FAILS` (exit 3
    at start), `FAKE_VALIDATOR_STARTUP_MILLIS` (slow start). In tests the JVM arguments go in through the
    `ValidationConfig` constructor (`jvmArguments`); see `ValidatorServerProfileValidatorTest.config(...)`.
* **`FakeValidatorServer`** – the fake validator as a server that is **already running** (a process of its own on a free port
  of `127.0.0.1`, started with `start(dir, engineArgs…)`, `url()`, `isRunning()`, `log()`, `validations()`, `close()` kills
  it); for the attach mode, the code under test must not start or stop it.
* **`StallingServer`** – sends the headers and the start of a body, then nothing (`url()`, `clientDisconnects(limit)`): time
  limits that must cover the whole response (`JdkHttpTransportTest`, `ValidatorAttachedProfileValidatorTest`).
* **`FakePackageServer`** – Jetty on `127.0.0.1`, free port: a package registry under `registry()`
  (`/registry/<name>` = npm-style versions with `dist.shasum`; `/registry/<name>/<version>` = 302 to `/cdn/…tgz`, as
  packages.fhir.org redirects) and a CI build server under `ciBuild()` (`/ci/ig/qas.json`,
  `/ci/ig/<org>/<repo>[/branches/<b>]/package.manifest.json` and `package.tgz`). `publish(name, version, archive)`
  lists the archive's SHA-1, `publish(…, shasum)` any (or `null` = none); `build(packageId, repo, branch|null,
  dateIso8601, manifestDate, archive)`; static `archive(name, version, fhirVersion, dependencies, files)`, `tgz(files)`,
  `sha1(bytes)`; `requests()` = paths asked for. Everything else is 404.
* **`SampleData`** – finds `testdata/` by walking up from the working directory: `r4()`, `r5()`, `samples()`,
  `testScript(suite, fileName)`; `wikiSamples()` = `docs/wiki/samples/` (the tested samples of the wiki page
  `docs/wiki/samples.md`: `first-suite/`, `mistakes/`, `first-suite.yml`). Changing one means changing the page.

New shared double: put it into `testrunner-test-support/src/test/java/at/hl7/testing/runner/testsupport/`, its
dependencies into that POM in compile scope. A double used by one module only stays in that module's `src/test`.
