package at.hl7.testing.runner.core.engine;

import at.hl7.testing.runner.core.report.ActionResult;
import at.hl7.testing.runner.core.report.PhaseKind;

/** Told by a {@link TestScriptExecution} about every action that ended, for {@link RunListener#actionFinished}. */
@FunctionalInterface
interface ActionObserver {

    /** Nobody is told. */
    ActionObserver NONE = (phase, phaseName, action) -> {
    };

    void finished(PhaseKind phase, String phaseName, ActionResult action);
}
