# Run control and parallelism

## Run control (ADR-0013)

`ExecutionConfig.timeout`, `testScriptTimeout` (both `Duration`, null = none, must be > 0) and `failFast` (default false).
`RunControl` (public, one per run, `TestRunner.run(configuration, control)`; `run(configuration)` makes one; reuse ⇒
`IllegalStateException`): `cancel(reason)` (public, first reason wins), `isCancelled()`; package-private `begin` (run
deadline = start + timeout), `stopStarting` (fail-fast), `abortReason()` (cancel or run timeout), `startReason()` (abort or
fail-fast), `applied`/`stopReason()` (logged "The run ended early: …"). `Deadline` (per execution, in `ExecutionEnvironment`)
= `RunControl.abortReason()` or the TestScript's own deadline. Checked **between actions only**, nothing is interrupted – so
every request needs an end of its own: `http.TimeLimitedHttp.send` limits the whole exchange (the JDK's `HttpRequest.timeout`
ends with the headers; never use it alone); `TestScriptExecution.runActions(…, stoppable)` – teardown is `stoppable = false`.
Messages: "Stopped before the next action: the TestScript timeout of 2m has passed", "Skipped: …", "Not started: fail-fast:
TestScript 02_b ended with FAIL".

**Reports always (M2.4).** `TestRunner.run(configuration, control)` → `start` in a `try/finally` that calls
`control.finish()` (also on a `ConfigurationException`, so `awaitFinished` returns). `RunProgress` records found / started /
finished TestScripts; `publish(run, progress, reason)` writes reports + `runFinished` **once** (`publishOnce`): at the end,
after any `RuntimeException`/`Error` (logged, published, rethrown), or from `RunControl.reportNow()` (shutdown that cannot
wait). A TestScript without a result: started ⇒ `error` "Did not end: <reason>", else `skip` "Not started: <reason>"
(`TestScriptResults`). Listener calls go through `RunListeners.tell`: a throwing listener is logged, never stops the run. App: `RunCommand`
(`ContextClosedEvent`) → `stop(control, testrunner.shutdown-grace)`. Tests: `RunControlTest` (uses `InMemoryFhirServer.delay`
for the time limits and `beforeAnswer` + latches where the order of parallel TestScripts matters,
`Harness.limits`/`control`/`failingOn`/`listener`), `RunCommandTest.stop…`, `ShutdownIT` (app in its own JVM, SIGTERM via
`Process.destroy`).

## Parallelism (ADR-0008)

`execution.parallelism` (default 1) = TestScripts at once on a fixed pool of platform threads `testscript-N`; the
actions of one TestScript always run in order on one thread. Shared: HTTP transport, request counter, validator,
report list, `CapabilityCheck`. Results are reported in discovery order. TestScripts touching the same server data can
interfere – that is why the default is 1. Remedies: `${testrunner.testScriptId}`/`uuid` in fixtures (data of their
own), or `suites[n].parallel: false` (`SuiteConfig.parallel`): with parallelism > 1, `RunScheduler.runAll` runs those
TestScripts one after the other first, then the rest in the pool.
