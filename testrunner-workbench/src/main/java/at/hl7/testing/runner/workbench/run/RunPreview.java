package at.hl7.testing.runner.workbench.run;

import jakarta.annotation.Nonnull;
import jakarta.annotation.Nullable;

import java.util.List;

/**
 * What a run would do, said before anything starts – "the UI says which are missing, and which package it would download, before it
 * starts" (ADR-0032): the problems that would keep it from starting (as exit code 2 does on the command line), the environment
 * variables the server profiles refer to and that are not set, the TestScripts it would run, and the configuration it would write
 * as {@code effective-config.yml}. Nothing is sent, written or started.
 *
 * @param ready              whether it can start: no problem
 * @param mode               {@code run} or {@code check}
 * @param problems           what keeps it from starting, one per thing
 * @param warnings           what a person should know before it starts: no validator, a moving IG, a server of another FHIR version
 * @param missingEnvironment the names of the environment variables that a server profile refers to and that are not set; they can
 *                           be given in {@link StartRun#secrets()} for this run
 * @param suites             the suites, as they would run
 * @param testScripts        the TestScripts, in the order of the run; empty while there are problems
 * @param effectiveConfig    the {@code testrunner.*} configuration of the run, credentials as references; none while a suite or server
 *                           cannot be resolved
 */
public record RunPreview(boolean ready, @Nonnull String mode, @Nonnull List<String> problems,
                         @Nonnull List<String> warnings, @Nonnull List<String> missingEnvironment,
                         @Nonnull List<PlannedSuite> suites, @Nonnull List<ListedTestScript> testScripts,
                         @Nullable String effectiveConfig) {

    public RunPreview {
        problems = List.copyOf(problems);
        warnings = List.copyOf(warnings);
        missingEnvironment = List.copyOf(missingEnvironment);
        suites = List.copyOf(suites);
        testScripts = List.copyOf(testScripts);
    }
}
