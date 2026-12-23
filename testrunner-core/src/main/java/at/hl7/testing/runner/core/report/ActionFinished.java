package at.hl7.testing.runner.core.report;

import jakarta.annotation.Nonnull;

/**
 * An operation or assertion of a running TestScript has ended, told to
 * {@link at.hl7.testing.runner.core.engine.RunListener#actionFinished}. The same {@link ActionResult} is later part of
 * the {@link PhaseResult} of the TestScript's result.
 *
 * @param index     position of the TestScript in the run, as in {@link TestScriptResult#index()}
 * @param phase     the phase the action belongs to
 * @param phaseName name of the phase, the test's name for {@link PhaseKind#TEST}
 * @param action    what happened, with the request id where there is one
 */
public record ActionFinished(int index, @Nonnull PhaseKind phase, @Nonnull String phaseName,
                             @Nonnull ActionResult action) {
}
