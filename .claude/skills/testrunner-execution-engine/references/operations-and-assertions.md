# Operations and assertions

What each needs, how it is evaluated, and the steps to add one.

## Operations (`model.Operation`, `RequestFactory`)

* `OperationType.fromCode` maps both R4 (`testscript-operation-codes`) and R5 (`restful-interaction`) codes;
  unknown ⇒ `OTHER`, which needs explicit `method` and `url`/`params`. `defaultMethod()`: read/vread/history/search/
  capabilities GET, update PUT, patch PATCH, delete DELETE, create/transaction/batch/operation POST.
* URL precedence: `url` as is → `[base]/[resource][params]` → derived from type: `[base]` for transaction/batch,
  `[base]/metadata` for capabilities, `[base]/[type]/[id](/_history(/[vid]))` from `targetId`, `[base]/[type]`.
* Body from `sourceId` (fixture, kept response or kept request). `responseId` keeps the response, `requestId` the
  request as sent (placeholders resolved), for later `sourceId`/variables.
* What an operation needs whatever its values are is in `ActionRules.problems(operation)`: no `targetId` on
  search/create, no `params` on create/transaction/batch, a method (explicit or the type's default), a `sourceId`
  for POST/PUT/PATCH except search/operation/capabilities, enough for a URL (`url`, or `params` + resource for
  read/vread/update/delete/patch, or type with fixed URL/`targetId`/`resource`/`sourceId`). Checked before the run
  (`TestScriptChecks` ⇒ Load error, nothing sent) and again in `RequestFactory.create`.
* Headers: a `requestHeader` replaces the derived `Accept`/`Content-Type` (names without case); a repeated one is sent with
  each value.
* `update` to an instance URL `[base]/[type]/[id]` (type = the body's resource type) sets the body's id to `[id]`;
  any other URL, e.g. a conditional update `[base]/[type]?[search]`, sends the body unchanged (`instanceId`).
* Every text value of an operation or assertion may contain `${variable}` (`withValues`), as in the PoC.

**Adding an operation type** – only needed for a default method or URL; an unknown code already runs as `OTHER`
with explicit `method` and `url`/`params`. A constant in `OperationType` → its R4 and R5 codes in `fromCode` → a
case in `defaultMethod()` (exhaustive switch, will not compile without it) → `ActionRules`, only where the type
differs: `problems` (forbidden `targetId`/`params`), `sendsWithoutSource` (may send without `sourceId`, like
search/operation/capabilities), `fixedUrl` (like transaction/batch/capabilities), `needsResource` (needs a resource
type with `params`) → `RequestFactory`: `url` (fixed URL, suffix like history), `targetUrl` (suffix after
`[type]/[id]`, like vread/history) → `TestScriptMapper`
needs nothing (it calls `fromCode`) → tests in `OperationsTest` asserting
`server.requestLines()`, extending `InMemoryFhirServer` if it must answer the new request; if a sample uses it,
`R4SupportTest.mapsEveryOperationTypeOfTheSampleScript` and `EndToEndIT`.

## Assertions (`model.Assertion`, sealed `model.Check`, `AssertionEvaluator`)

One `Check` per assertion (FHIR invariants tst-5/tst-6, enforced when mapping): `ContentType`, `Expression`
(FHIRPath, version-correct), `HeaderField`, `Path` (JSONPath/XPath via `content.PathEvaluator`), `Resource`,
`Response` (code + HTTP status from the version's table), `ResponseCode`, `ValidateProfile`, `MinimumId`
(source contains every element/value of the fixture, id ignored; `content.FhirElement.notContainedIn`, same rules as
the capability check, all differences listed), `NavigationLinks` (Bundle has `first`, `last` and `next` links;
`false` expects them incomplete; non-Bundle ⇒ fail). Both only allow operator `equals` (the default).
**Not supported, reported as `error` when they run**: `RequestMethod`, `RequestUrl` (would test a client; the runner
is the client), operator `manualEval`. `ActionRules.supported(check)` (sealed switch) and
`ActionRules.unsupported(assertion)` (the reason, or `null`) decide; `AssertionEvaluator.evaluate` throws that
reason first. Before anything is sent, `TestScriptChecks.unsupportedWarnings` (in `TestRunner.execute`, logged
WARN) turns each into a **warning on the Setup**, `Test 'x', action 2: requestURL is not supported – …; the
assertion will be an error when it runs` (decision M1.3: no `Load` error, the rest of the TestScript runs). With
`Load` problems the warnings follow them in the `Load` phase. `ActionRules.problems` skips the operator check of an
unsupported assertion.

* **One decision, run and preview** (`AssertionDecision.decide`): pass; `AssertionFailure` ⇒ fail (`warningOnly` ⇒ pass +
  warning, `stopTestOnFail` ⇒ the phase stops); `ValidationSkipped` ⇒ pass + warning;
  `TestScriptException`/`ValidatorUnavailableException` ⇒ error and the phase stops. `TestScriptExecution.check` logs by its
  `Kind`; `AssertionPreview` (public: `preview(Assertion, Subject)` →
  `Verdict(outcome, description, message, warning, requestId)`) runs `ActionRules.problems` first, refuses `${var}` (a run's
  values), then the same `AssertionEvaluator` on an `ExecutionState` made of the `Subject` (exchange, fixtures, kept
  exchanges). Test it like a run: `AssertionPreviewMatchesRunTest`. Expressions alone: `evaluate.ExpressionEvaluator`.
* Source: `sourceId` (fixture, response or **request** – `Source.Request`, kept by `operation.requestId` via
  `ExecutionState.exchanged`) else the last response, or the last request with `direction = request`
  (`AssertionEvaluator.onRequest`); none ⇒ error. A request has headers and body but no status: `response`/
  `responseCode` on it ⇒ error; `targetId` naming a requestId ⇒ Load error (`TestScriptChecks`).
* `ActionRules.defaultOperator(check)`/`allowedOperators(check)` (sealed switches) fix default and allowed operators
  per check; `ActionRules.operator(assertion)` picks the operator or throws. An operator outside the list, or one
  that `Operators.needsValue` without `value`/`compareToSourceId` on headerField/path/expression, is a **Load** error
  (`ActionRules.problems(assertion)` from `TestScriptChecks`). `Operators.apply(op, Object actual, Object expected)`
  does the comparison (`equals`, `notEquals`, `in`, `notIn`, `greaterThan`, `lessThan`, `empty`, `notEmpty`,
  `contains`, `notContains`, `eval`). **Typed (M5.2, ADR-0016):** an `expression` value keeps its FHIRPath type
  (`Values.value`: `BigDecimal` – integers converted –, `Boolean`, `model.FhirTemporal` for date/dateTime/instant/time
  from `HapiFhirPathEvaluator`, else `String`), also `compareToSourceExpression`; `Values.equal`/`order` read the other
  side as that type. `FhirTemporal.compare`: FHIRPath rules (offsets normalised to UTC, seconds+fraction one precision,
  a precision only one side has ⇒ `IllegalArgumentException` ⇒ `Values.IncomparableException` ⇒ `AssertionFailure`
  "…, but 'a' and 'b' cannot be compared: only 'b' has a day" – a **fail**, not an error). String vs String: `equals`
  text, `greaterThan`/`lessThan` numbers, then dates, then lexicographic. `contains` on text. `in`: a match wins,
  otherwise an incomparable entry fails. Variables stay text (`Values.single`). Tests: `OperatorsTest`,
  `FhirTemporalTest`.
* Expected value: `value`, or `compareToSourceId` + `compareToSourceExpression`/`compareToSourcePath`; if that finds nothing
  and `Operators.needsValue`, the assertion is an `error` (`AssertionEvaluator.expected`), never a `fail` or `pass`.
* `validateProfileId` must name an id in `TestScript.profile` (else error listing declared ids); see
  `testrunner-validation`.

**Adding a check**: a nested record in the sealed interface `core.model.Check` (the unsupported checks are records
there too) → read it in `TestScriptMapper.assertion` (`testrunner-fhir-versions`) → its operators and name in
`ActionRules.defaultOperator`/`allowedOperators`/`checkName`/`supported` → a
`case` in the `switch` of `AssertionEvaluator.evaluate` (the sealed switches will not compile without them) →
`core.engine.Describe.assertion` if it needs a readable description → tests in `AssertionsTest` and, for the rules,
`ChecksBeforeSendingTest` (via `Harness`/`Scripts`) and, if a sample uses it, `EndToEndIT`. Making
`requestMethod`/`requestURL` work means `supported` → `true` and a real case in `evaluate`.
