package at.hl7.testing.runner.workbench.workspace;

import jakarta.annotation.Nonnull;
import jakarta.annotation.Nullable;

/**
 * What the last <em>Check</em> of a server found, kept with the profile so that the list can show it.
 *
 * @param at          when it was checked, an ISO-8601 instant
 * @param reachable   whether the server answered
 * @param fhirVersion the FHIR version it reported ({@code R4}, {@code R5}); none if it did not answer
 * @param message     what the check found, in one line
 */
public record LastCheck(@Nonnull String at, boolean reachable, @Nullable String fhirVersion, @Nonnull String message) {
}
