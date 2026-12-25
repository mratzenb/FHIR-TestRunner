package at.hl7.testing.runner.workbench.run;

import jakarta.annotation.Nonnull;

import java.util.List;

/**
 * A phase of a TestScript: {@code load}, {@code setup}, {@code test} (one per test) or {@code teardown}.
 *
 * @param kind           the phase
 * @param name           its name; the name of the test for a {@code test}
 * @param outcome        {@code pass}, {@code fail}, {@code error} or {@code skip}
 * @param durationMs     how long it took
 * @param assertionCount how many assertions it has
 * @param messages       what the run says about the phase as a whole: why it was skipped, an error outside any action
 * @param actions        its operations and assertions, in order
 */
public record PhaseView(@Nonnull String kind, @Nonnull String name, @Nonnull String outcome, long durationMs,
                        int assertionCount, @Nonnull List<PhaseMessageView> messages, @Nonnull List<ActionView> actions) {

    public PhaseView {
        messages = List.copyOf(messages);
        actions = List.copyOf(actions);
    }
}
