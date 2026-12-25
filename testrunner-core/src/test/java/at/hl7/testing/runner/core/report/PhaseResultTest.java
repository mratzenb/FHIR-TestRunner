package at.hl7.testing.runner.core.report;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class PhaseResultTest {

    @Test
    void theTextsAreTheReasonsThenTheWarningsOfTheActionsAndThePhase() {
        PhaseResult phase = new PhaseResult(PhaseKind.SETUP, "Setup", Outcome.ERROR, Duration.ZERO, 1, List.of(
                action(Outcome.PASS, null, false), action(Outcome.PASS, "status is not 201", true),
                action(Outcome.FAIL, "got 404", false)),
                List.of(PhaseMessage.warning("unknown element"), PhaseMessage.of("Stopped before the next action")));

        assertThat(phase.texts()).containsExactly("got 404", "Stopped before the next action", "WARNING: unknown element",
                "WARNING: status is not 201");
    }

    private static ActionResult action(Outcome outcome, String message, boolean warning) {
        return new ActionResult(ActionResult.ASSERT, "responseCode", outcome, message, null, warning);
    }
}
