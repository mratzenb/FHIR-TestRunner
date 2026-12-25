package at.hl7.testing.runner.core.report;

import jakarta.annotation.Nonnull;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * The result of a phase: the load check, the setup, one test or the teardown.
 *
 * @param kind           which phase
 * @param name           the name, e.g. the name of the test
 * @param outcome        the combined outcome of the actions
 * @param duration       how long it took
 * @param assertionCount number of assertions declared in the phase
 * @param actions        the result of every action executed
 * @param messages       what the run says about the phase as a whole; what an action says is in {@code actions} only
 */
public record PhaseResult(@Nonnull PhaseKind kind, @Nonnull String name, @Nonnull Outcome outcome,
                          @Nonnull Duration duration, int assertionCount, @Nonnull List<ActionResult> actions,
                          @Nonnull List<PhaseMessage> messages) {

    public PhaseResult {
        actions = List.copyOf(actions);
        messages = List.copyOf(messages);
    }

    /**
     * Everything there is to say about the phase and its actions, for a report that does not list the actions: first why it
     * has its outcome, the main reason first, then the warnings, marked as such.
     */
    @Nonnull
    public List<String> texts() {
        List<String> texts = new ArrayList<>();
        actions.stream().filter(a -> !a.warning() && a.outcome() != Outcome.PASS && a.message() != null)
                .forEach(a -> texts.add(a.message()));
        messages.stream().filter(m -> !m.warning()).forEach(m -> texts.add(m.text()));
        messages.stream().filter(PhaseMessage::warning).forEach(m -> texts.add(ReportText.line(m)));
        actions.stream().filter(a -> a.warning() && a.message() != null).forEach(a -> texts.add(ReportText.line(a)));
        return texts;
    }

    /** A phase that was not executed. */
    @Nonnull
    public static PhaseResult skipped(@Nonnull PhaseKind kind, @Nonnull String name, int assertionCount,
                                      @Nonnull String reason) {
        return new PhaseResult(kind, name, Outcome.SKIP, Duration.ZERO, assertionCount, List.of(),
                List.of(PhaseMessage.of(reason)));
    }

    /** A phase that could not be executed at all. */
    @Nonnull
    public static PhaseResult error(@Nonnull PhaseKind kind, @Nonnull String name, @Nonnull Duration duration,
                                    @Nonnull String message) {
        return new PhaseResult(kind, name, Outcome.ERROR, duration, 0, List.of(), List.of(PhaseMessage.of(message)));
    }
}
