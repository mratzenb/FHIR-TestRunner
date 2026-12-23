package at.hl7.testing.runner.workbench.server;

import jakarta.annotation.Nonnull;
import jakarta.annotation.Nullable;

import java.util.List;

/**
 * What <em>Check</em> of a server found: its CapabilityStatement ({@code GET [base]/metadata}), set against the IGs of
 * the suites that use it (ADR-0032, ADR-0036). Information, never a block.
 *
 * @param server              the id of the server profile
 * @param status              the HTTP status of the answer
 * @param fhirVersion         the FHIR version the server reports, {@code R4} or {@code R5}; none if it reports none or one
 *                            no module here knows
 * @param reportedFhirVersion {@code CapabilityStatement.fhirVersion} as the server wrote it
 * @param software            the software and its version, as the server names them
 * @param resourceTypes       the resource types it serves
 * @param declaredProfiles    the profiles it declares ({@code rest.resource.profile} and {@code supportedProfile})
 * @param implementationGuides the IGs it declares ({@code CapabilityStatement.implementationGuide})
 * @param suites              the suites that use the server, each with what its IGs define against what the server declares
 * @param warnings            what to know: the server's version against the profile's and the suites'
 * @param problems            what keeps it from being a CapabilityStatement: an error status, no JSON, another resource
 * @param exchangeId          the request id of the exchange, to open it in the explorer
 * @param checkedAt           when, an ISO-8601 instant
 */
public record ServerCheck(@Nonnull String server, int status, @Nullable String fhirVersion,
                          @Nullable String reportedFhirVersion, @Nullable String software,
                          @Nonnull List<String> resourceTypes, @Nonnull List<String> declaredProfiles,
                          @Nonnull List<String> implementationGuides, @Nonnull List<SuiteComparison> suites,
                          @Nonnull List<String> warnings, @Nonnull List<String> problems, @Nonnull String exchangeId,
                          @Nonnull String checkedAt) {

    public ServerCheck {
        resourceTypes = List.copyOf(resourceTypes);
        declaredProfiles = List.copyOf(declaredProfiles);
        implementationGuides = List.copyOf(implementationGuides);
        suites = List.copyOf(suites);
        warnings = List.copyOf(warnings);
        problems = List.copyOf(problems);
    }

    /**
     * The profiles a suite's IGs define against those the server declares – as information: what the server enforces is
     * the server's configuration, and the workbench does not change it.
     *
     * @param suite         the name of the suite
     * @param fhirVersion   the suite's FHIR version
     * @param igs           the ids of the IG entries of the suite
     * @param declaredNoIg  declared by the server, and no IG of the suite defines it (a server may list the profiles of the
     *                      specification as well)
     * @param igNotDeclared defined by an IG of the suite (a profile of a resource), and the server does not declare it
     * @param problems      what could not be compared: an IG that cannot be resolved
     */
    public record SuiteComparison(@Nonnull String suite, @Nonnull String fhirVersion, @Nonnull List<String> igs,
                                  @Nonnull List<String> declaredNoIg, @Nonnull List<String> igNotDeclared,
                                  @Nonnull List<String> problems) {

        public SuiteComparison {
            igs = List.copyOf(igs);
            declaredNoIg = List.copyOf(declaredNoIg);
            igNotDeclared = List.copyOf(igNotDeclared);
            problems = List.copyOf(problems);
        }
    }
}
