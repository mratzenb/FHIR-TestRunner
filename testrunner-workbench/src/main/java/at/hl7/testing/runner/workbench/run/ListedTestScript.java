package at.hl7.testing.runner.workbench.run;

import jakarta.annotation.Nonnull;
import jakarta.annotation.Nullable;

import java.util.List;

/**
 * A TestScript a run would run, as {@code --list} says it (ADR-0014).
 *
 * @param index       its position in the run, from 1
 * @param suite       its suite
 * @param file        the file name
 * @param fhirVersion its FHIR version; none if it cannot be read
 * @param name        its name for reports; none if it cannot be read
 * @param url         {@code TestScript.url}, if it has one
 * @param tests       the names of the tests that would run
 * @param testCount   how many tests the TestScript has, selected or not
 * @param destinations the {@code TestScript.destination} indexes it names; more than one means it addresses several servers and
 *                    each must be mapped in the suite (ADR-0019)
 * @param problem     why the file cannot be read; the run reports it as an error
 */
public record ListedTestScript(int index, @Nonnull String suite, @Nonnull String file, @Nullable String fhirVersion,
                               @Nullable String name, @Nullable String url, @Nonnull List<String> tests, int testCount,
                               @Nullable String problem, @Nonnull List<Integer> destinations) {

    public ListedTestScript {
        tests = List.copyOf(tests);
        destinations = List.copyOf(destinations);
    }
}
