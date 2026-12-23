package at.hl7.testing.runner.core.report;

import jakarta.annotation.Nonnull;

import java.nio.file.Path;

/**
 * A TestScript is about to be loaded and run, told to {@link at.hl7.testing.runner.core.engine.RunListener#testScriptStarted}.
 * Its name, URL and FHIR version are not known yet; {@link TestScriptResult} has them when it ends.
 *
 * @param index  position of the TestScript in the run, starting at 1, as in {@link TestScriptResult#index()}
 * @param total  how many TestScripts the run has (after the selection)
 * @param suite  name of the suite
 * @param source the file the TestScript is read from
 */
public record TestScriptStarted(int index, int total, @Nonnull String suite, @Nonnull Path source) {
}
