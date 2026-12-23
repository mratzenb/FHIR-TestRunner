package at.hl7.testing.runner.workbench.generator;

import jakarta.annotation.Nonnull;
import jakarta.annotation.Nullable;

import java.util.List;

/**
 * What a generation is for.
 *
 * @param kind      what kind of thing it is
 * @param reference the canonical URL of a profile, a resource type, the id of a server profile or the text of a
 *                  CapabilityStatement; {@code null} for {@link TargetKind#EXCHANGE}
 * @param exchanges the exchanges the author chose, for {@link TargetKind#EXCHANGE}; empty otherwise
 */
public record Target(@Nonnull TargetKind kind, @Nullable String reference, @Nonnull List<ExchangeData> exchanges) {

    public Target {
        exchanges = List.copyOf(exchanges);
    }

    /** One or more exchanges. */
    @Nonnull
    public static Target exchanges(@Nonnull List<ExchangeData> exchanges) {
        return new Target(TargetKind.EXCHANGE, null, exchanges);
    }

    /** A resource type, a profile or the like, by its reference. */
    @Nonnull
    public static Target of(@Nonnull TargetKind kind, @Nonnull String reference) {
        return new Target(kind, reference, List.of());
    }
}
