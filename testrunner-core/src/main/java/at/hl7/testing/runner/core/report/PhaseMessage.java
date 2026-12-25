package at.hl7.testing.runner.core.report;

import jakarta.annotation.Nonnull;
import jakarta.annotation.Nullable;

/**
 * What a run says about a phase as a whole: why it was skipped, a problem outside of any action, a warning about the
 * TestScript. What an action says is in its {@link ActionResult}.
 *
 * @param text      the message, without a mark that it is a warning
 * @param warning   whether it is only a warning and does not decide the outcome
 * @param requestId the request it is about, e.g. of a fixture that could not be created, or {@code null}
 * @param fixture   the id of the fixture it is about, or {@code null}
 */
public record PhaseMessage(@Nonnull String text, boolean warning, @Nullable String requestId, @Nullable String fixture) {

    /** Why the phase has its outcome. */
    @Nonnull
    public static PhaseMessage of(@Nonnull String text) {
        return new PhaseMessage(text, false, null, null);
    }

    @Nonnull
    public static PhaseMessage warning(@Nonnull String text) {
        return new PhaseMessage(text, true, null, null);
    }
}
