package at.hl7.testing.runner.workbench.suite;

import at.hl7.testing.runner.workbench.ig.IgCheck;
import at.hl7.testing.runner.workbench.workspace.IgEntry;
import jakarta.annotation.Nonnull;
import jakarta.annotation.Nullable;

/**
 * An IG of a suite and what resolving it found.
 *
 * @param id    the id of the IG entry the suite lists
 * @param entry the entry; none if the suite lists an id that no entry has (an edited file)
 * @param check what resolving it found; none if there is no entry
 */
public record SuiteIg(@Nonnull String id, @Nullable IgEntry entry, @Nullable IgCheck check) {
}
