package at.hl7.testing.runner.workbench.generate;

import jakarta.annotation.Nonnull;
import jakarta.annotation.Nullable;

import java.util.List;

/**
 * What a generation is for, as the API names it.
 *
 * @param kind        {@code profile}, {@code resource-type}, {@code capability-statement}, {@code server} or {@code exchange}
 * @param reference   the canonical URL of a profile, a resource type, the id of a server profile; none for an exchange and for a
 *                    CapabilityStatement
 * @param text        the text of a CapabilityStatement, JSON or XML, for {@code capability-statement}; the alternative is the
 *                    exchange of the explorer that read it ({@code GET [base]/metadata}), named in {@code exchangeIds}
 * @param exchangeIds the exchanges of the explorer's session the author chose, for {@code exchange}, or the one whose response is
 *                    the CapabilityStatement for {@code capability-statement}
 */
public record TargetSpec(@Nonnull String kind, @Nullable String reference, @Nullable String text,
                         @Nonnull List<String> exchangeIds) {

    public TargetSpec(@Nonnull String kind, @Nullable String reference, @Nullable String text,
                      @Nullable List<String> exchangeIds) {
        this.kind = kind;
        this.reference = reference;
        this.text = text == null || text.isBlank() ? null : text;
        this.exchangeIds = exchangeIds == null ? List.of() : List.copyOf(exchangeIds);
    }

    /** A target without text: a profile, a resource type, a server, or exchanges. */
    public TargetSpec(@Nonnull String kind, @Nullable String reference, @Nullable List<String> exchangeIds) {
        this(kind, reference, null, exchangeIds);
    }
}
