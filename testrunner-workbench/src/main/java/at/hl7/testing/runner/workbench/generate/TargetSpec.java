package at.hl7.testing.runner.workbench.generate;

import jakarta.annotation.Nonnull;
import jakarta.annotation.Nullable;

import java.util.List;

/**
 * What a generation is for, as the API names it.
 *
 * @param kind        {@code profile}, {@code resource-type}, {@code capability-statement}, {@code server} or {@code exchange}
 * @param reference   the canonical URL of a profile, a resource type, the id of a server profile; none for an exchange
 * @param exchangeIds the exchanges of the explorer's session the author chose, for {@code exchange}
 */
public record TargetSpec(@Nonnull String kind, @Nullable String reference, @Nonnull List<String> exchangeIds) {

    public TargetSpec(@Nonnull String kind, @Nullable String reference, @Nullable List<String> exchangeIds) {
        this.kind = kind;
        this.reference = reference;
        this.exchangeIds = exchangeIds == null ? List.of() : List.copyOf(exchangeIds);
    }
}
