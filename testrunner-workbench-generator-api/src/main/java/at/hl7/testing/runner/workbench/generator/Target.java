package at.hl7.testing.runner.workbench.generator;

import jakarta.annotation.Nonnull;
import jakarta.annotation.Nullable;

import java.util.List;

/**
 * What a generation is for.
 *
 * @param kind      what kind of thing it is
 * @param reference the canonical URL of a profile, a resource type or the id of a server profile; {@code null} for
 *                  {@link TargetKind#EXCHANGE} and {@link TargetKind#CAPABILITY_STATEMENT}
 * @param text      the text of a CapabilityStatement, JSON or XML, for {@link TargetKind#CAPABILITY_STATEMENT}; {@code null}
 *                  otherwise. It is data the author gave or read from a server through the explorer: the generator gets no URL
 *                  to fetch it from
 * @param exchanges the exchanges the author chose, for {@link TargetKind#EXCHANGE}; empty otherwise
 */
public record Target(@Nonnull TargetKind kind, @Nullable String reference, @Nullable String text,
                     @Nonnull List<ExchangeData> exchanges) {

    public Target {
        exchanges = List.copyOf(exchanges);
    }

    /** One or more exchanges. */
    @Nonnull
    public static Target exchanges(@Nonnull List<ExchangeData> exchanges) {
        return new Target(TargetKind.EXCHANGE, null, null, exchanges);
    }

    /** A resource type, a profile or the like, by its reference. */
    @Nonnull
    public static Target of(@Nonnull TargetKind kind, @Nonnull String reference) {
        return new Target(kind, reference, null, List.of());
    }

    /** A CapabilityStatement, as its text. */
    @Nonnull
    public static Target capabilityStatement(@Nonnull String text) {
        return new Target(TargetKind.CAPABILITY_STATEMENT, null, text, List.of());
    }
}
