package at.hl7.testing.runner.workbench.run;

import jakarta.annotation.Nonnull;

/**
 * A {@code TestScript.destination} index of a suite and the server it is sent to (ADR-0019).
 *
 * @param index     the destination index, 1, 2, …
 * @param server    the id of the server profile
 * @param serverUrl that server's base URL
 */
public record PlannedDestination(int index, @Nonnull String server, @Nonnull String serverUrl) {
}
