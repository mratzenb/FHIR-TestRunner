package at.hl7.testing.runner.workbench.run;

import jakarta.annotation.Nonnull;
import jakarta.annotation.Nullable;

import java.util.List;

/**
 * A suite as a run would use it: where, against which server, with which IGs resolved (ADR-0032, ADR-0036).
 *
 * @param name          the suite
 * @param fhirVersion   {@code AUTO}, {@code R4} or {@code R5}
 * @param server        the id of the server profile it runs against; none in check mode if it has none
 * @param serverUrl     that server's base URL
 * @param igs           what the validator is told to load: {@code name#version} with the version found, or an absolute path –
 *                      a moving reference such as {@code 2.1.x} or {@code #current} is already what it resolves to
 * @param validatorCost what validating this suite costs, said before it starts; none if the suite has no IG
 * @param destinations  the servers of the suite's destination indexes, for TestScripts that address several servers
 *                      (ADR-0019), in index order; none in check mode, where nothing is sent
 */
public record PlannedSuite(@Nonnull String name, @Nonnull String fhirVersion, @Nullable String server,
                           @Nullable String serverUrl, @Nonnull List<String> igs, @Nullable String validatorCost,
                           @Nonnull List<PlannedDestination> destinations) {

    public PlannedSuite {
        igs = List.copyOf(igs);
        destinations = List.copyOf(destinations);
    }
}
