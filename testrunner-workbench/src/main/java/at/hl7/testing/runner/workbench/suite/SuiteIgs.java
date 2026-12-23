package at.hl7.testing.runner.workbench.suite;

import jakarta.annotation.Nonnull;
import jakarta.annotation.Nullable;

import java.util.List;

/**
 * The IGs bound to a suite, resolved as a run would (ADR-0036).
 *
 * @param suite         the name of the suite
 * @param fhirVersion   the suite's FHIR version, {@code AUTO}, {@code R4} or {@code R5}
 * @param igs           the IGs in the order the suite lists them, each with what resolving found
 * @param problems      what is wrong with them together, as the suite uses them: an IG that cannot be used, one for
 *                      another FHIR version than the suite's, a canonical URL that two of them define; a suite with a
 *                      problem does not run
 * @param validatorCost what a run with these IGs costs, said before it is done: the managed validator it starts; none
 *                      if the suite has no IG
 */
public record SuiteIgs(@Nonnull String suite, @Nonnull String fhirVersion, @Nonnull List<SuiteIg> igs,
                       @Nonnull List<String> problems, @Nullable String validatorCost) {

    public SuiteIgs {
        igs = List.copyOf(igs);
        problems = List.copyOf(problems);
    }
}
