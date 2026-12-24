package at.hl7.testing.runner.workbench.author;

import jakarta.annotation.Nonnull;
import jakarta.annotation.Nullable;

import java.util.List;

/**
 * Setup, a test or teardown.
 *
 * @param kind             {@code setup}, {@code test} or {@code teardown}
 * @param path             {@code setup}, {@code test[1]}, {@code teardown}: what an edit names
 * @param name             the name of a test
 * @param description      its description
 * @param allowsAssertions whether it may hold assertions: teardown holds operations only
 * @param actions          the operations and assertions in the order they run
 */
public record StructurePart(@Nonnull String kind, @Nonnull String path, @Nullable String name, @Nullable String description,
                            boolean allowsAssertions, @Nonnull List<StructureAction> actions) {

    public StructurePart {
        actions = List.copyOf(actions);
    }
}
