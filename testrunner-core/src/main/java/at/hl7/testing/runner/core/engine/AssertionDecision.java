package at.hl7.testing.runner.core.engine;

import at.hl7.testing.runner.core.model.Assertion;
import at.hl7.testing.runner.core.report.ActionResult;
import at.hl7.testing.runner.core.report.Outcome;
import at.hl7.testing.runner.core.spi.ValidatorUnavailableException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.function.Supplier;

/**
 * What the runner decides about one assertion: the outcome it has in the result, and whether the phase goes on. The one
 * place of the rule, so that a run ({@link TestScriptExecution}) and a preview ({@link AssertionPreview}) cannot
 * disagree:
 * <ul>
 *   <li>the assertion holds: {@code pass};</li>
 *   <li>it does not hold ({@link AssertionFailure}): {@code fail} and the phase goes on – with {@code warningOnly} it is
 *       {@code pass} with a warning instead, and with {@code stopTestOnFail} the phase stops;</li>
 *   <li>validation is switched off ({@link AssertionEvaluator.ValidationSkipped}): {@code pass} with a warning, never
 *       silently;</li>
 *   <li>it cannot be evaluated ({@link TestScriptException}, {@link ValidatorUnavailableException}): {@code error}, and
 *       the phase stops;</li>
 *   <li>evaluating it throws anything else, which is a bug: {@code error} as well, so that the other results stay and the
 *       teardown runs.</li>
 * </ul>
 *
 * @param kind      which of the cases
 * @param result    the action result for the report, with the message a report shows
 * @param reason    the reason alone: what did not hold, why it could not be evaluated, or the warning; {@code null} for
 *                  a plain pass
 * @param goesOn    whether the phase goes on with its next action
 */
record AssertionDecision(Kind kind, ActionResult result, String reason, boolean goesOn) {

    private static final Logger log = LoggerFactory.getLogger(AssertionDecision.class);

    enum Kind {
        /** The assertion holds, possibly with a warning. */
        PASSED,
        /** Not checked, because validation is off. */
        NOT_CHECKED,
        /** Does not hold, but only reported as warning. */
        WARNING_ONLY,
        /** Does not hold. */
        FAILED,
        /** Does not hold, and the test stops. */
        FAILED_AND_STOPS,
        /** Cannot be evaluated. */
        ERROR
    }

    /**
     * Evaluates and decides.
     *
     * @param described the assertion as the report describes it
     * @param template  the assertion as written, for {@code warningOnly} and {@code stopTestOnFail}
     * @param requestId the request of the last response, named if the assertion fails; a passed assertion names the
     *                  request of the source it checked
     * @param evaluate  evaluates the assertion; throws what {@link AssertionEvaluator#evaluate} throws
     */
    static AssertionDecision decide(String described, Assertion template, String requestId,
                                    Supplier<AssertionEvaluator.Evaluation> evaluate) {
        try {
            AssertionEvaluator.Evaluation evaluation = evaluate.get();
            String checked = evaluation.source().requestId();
            return new AssertionDecision(Kind.PASSED, new ActionResult(ActionResult.ASSERT, described, Outcome.PASS,
                    evaluation.warning(), checked, evaluation.warning() != null), evaluation.warning(), true);
        } catch (AssertionFailure e) {
            return failed(described, template, e.getMessage(), requestId);
        } catch (AssertionEvaluator.ValidationSkipped e) {
            return new AssertionDecision(Kind.NOT_CHECKED, new ActionResult(ActionResult.ASSERT, described, Outcome.PASS,
                    e.getMessage(), requestId, true), e.getMessage(), true);
        } catch (TestScriptException | ValidatorUnavailableException e) {
            return error(described, e.getMessage(), requestId);
        } catch (RuntimeException e) {
            log.error("Unexpected error while evaluating {}", described, e);
            return error(described, "Unexpected error: " + e, requestId);
        }
    }

    private static AssertionDecision error(String described, String reason, String requestId) {
        String message = "Assert " + described + " could not be evaluated: " + reason;
        return new AssertionDecision(Kind.ERROR, new ActionResult(ActionResult.ASSERT, described, Outcome.ERROR,
                message, requestId, false), reason, false);
    }

    private static AssertionDecision failed(String described, Assertion template, String reason, String requestId) {
        String message = "Assert failed: " + described + reference(requestId) + " - " + reason;
        if (template.warningOnly()) {
            return new AssertionDecision(Kind.WARNING_ONLY, new ActionResult(ActionResult.ASSERT, described,
                    Outcome.PASS, message, requestId, true), reason, true);
        }
        boolean stops = template.stopTestOnFail();
        return new AssertionDecision(stops ? Kind.FAILED_AND_STOPS : Kind.FAILED, new ActionResult(ActionResult.ASSERT,
                described, Outcome.FAIL, message, requestId, false), reason, !stops);
    }

    static String reference(String requestId) {
        return requestId == null ? "" : " [" + requestId + "]";
    }
}
