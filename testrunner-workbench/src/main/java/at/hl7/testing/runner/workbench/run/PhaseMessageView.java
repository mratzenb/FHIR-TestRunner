package at.hl7.testing.runner.workbench.run;

import jakarta.annotation.Nonnull;
import jakarta.annotation.Nullable;

/**
 * What a run says about a phase as a whole; what an action says is with the action.
 *
 * @param text      the message
 * @param warning   whether it does not decide the outcome
 * @param requestId the request it is about, e.g. of a fixture that could not be created
 * @param fixture   the id of the fixture it is about
 */
public record PhaseMessageView(@Nonnull String text, boolean warning, @Nullable String requestId,
                               @Nullable String fixture) {
}
