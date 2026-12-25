# Run control and parallelism in the code

The settings and what a limit does: `docs/configuration.md` › Run control, ADR-0013, ADR-0008.

## Run control

* `RunControl` (public, one per run, a second use is an `IllegalStateException`): `cancel(reason)` (the first reason wins),
  `isCancelled()`, `awaitFinished`, `reportNow()`. Package-private: `begin` (deadline of the run), `stopStarting` (fail-fast),
  `abortReason()` (cancel or run timeout), `startReason()` (that or fail-fast, asked by `RunScheduler` before each start),
  `applied`/`stopReason()` (for the log).
* `Deadline` (one per execution, in `ExecutionEnvironment`) = `RunControl.abortReason()` or the TestScript's own deadline.
  `TestScriptExecution.runActions(…, stoppable)` asks it between actions; the teardown is `stoppable = false`.
* Nothing is interrupted, so **every request needs an end of its own**: `http.TimeLimitedHttp.send` limits the whole exchange.
  The JDK's `HttpRequest.timeout` ends with the headers; never use it alone. A package download has no limit as a whole, only
  for the time without a byte (`ig.StallLimitedStream`).
* **Reports always:** `TestRunner.run` and `check` call `start` in a `try/finally` with `control.finish()`, also after a
  `ConfigurationException`, so that `awaitFinished` returns. `RunProgress` knows what was found, started and finished;
  `publishOnce` writes the reports once, whoever asks first: the end, an exception (rethrown afterwards) or `reportNow()`.
  `TestScriptResults` builds the result of a TestScript that did not start or did not end.
* `RunListeners.tell` logs a listener that throws and goes on.
* App: `RunCommand` cancels on `ContextClosedEvent` and waits for `testrunner.shutdown-grace`.
* Tests: `RunControlTest` (`InMemoryFhirServer.delay` for the limits; `beforeAnswer` with latches where the order of parallel
  TestScripts matters; `Harness.limits`/`control`/`failingOn`/`listener`), `RunCommandTest.stop…`, `ShutdownIT` (an own JVM,
  SIGTERM).

## Parallelism

`RunScheduler.runAll`: with `parallelism` > 1 first the TestScripts of suites with `parallel: false`, one by one, then the others
on a fixed pool of platform threads `testscript-N`. The actions of one TestScript stay on one thread. Shared between them, so
thread-safe: HTTP transport, request counter, validator, report list, `CapabilityCheck`.
