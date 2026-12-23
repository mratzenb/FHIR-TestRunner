package at.hl7.testing.runner.workbench.generate;

import at.hl7.testing.runner.core.engine.AssertionPreview;
import at.hl7.testing.runner.core.model.FhirVersion;
import at.hl7.testing.runner.core.spi.FhirVersionSupport;
import at.hl7.testing.runner.workbench.explore.Explorer;
import at.hl7.testing.runner.workbench.generator.ExchangeData;
import jakarta.annotation.Nonnull;
import jakarta.annotation.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * What an exchange of the explorer suggests to assert (ADR-0034): the status, the content type, the resource type, the values of
 * its elements and an id to keep – every one with its <em>preview</em>, what the runner would decide about it on this exchange,
 * by the engine's own evaluation. None is on by default beyond the status; the author ticks the ones they want and starts the
 * {@code exchange} generator with their ids.
 */
public final class Suggestions {

    private final Explorer explorer;

    public Suggestions(@Nonnull Explorer explorer) {
        this.explorer = explorer;
    }

    /**
     * The suggestions for an exchange of this session.
     *
     * @param version {@code R4} or {@code R5}; the version of the exchange's server, else the newest, if absent
     * @throws at.hl7.testing.runner.workbench.common.WorkbenchException {@code not-found} for an exchange that is not in this
     *                            session, {@code validation} for a version that has no module, {@code evaluation-timeout}
     */
    @Nonnull
    public List<SuggestionView> forExchange(@Nonnull String exchangeId, @Nullable String version) {
        ExchangeData data = explorer.exchangeData(exchangeId);
        FhirVersion fhirVersion = explorer.versionOf(exchangeId, version);
        FhirVersionSupport support = explorer.supportFor(fhirVersion);
        List<ExchangeSuggestions.Suggestion> suggestions = ExchangeSuggestions.of(data);
        return explorer.bounded(() -> {
            List<SuggestionView> views = new ArrayList<>();
            for (ExchangeSuggestions.Suggestion suggestion : suggestions) {
                if (suggestion.isVariable()) {
                    views.add(new SuggestionView(suggestion.id(), suggestion.label(), "variable", false, null, null, null));
                    continue;
                }
                AssertionPreview.Verdict verdict = ExchangeSuggestions.preview(suggestion, data, fhirVersion, support);
                views.add(new SuggestionView(suggestion.id(), suggestion.label(), "assertion", suggestion.defaultOn(),
                        verdict.outcome().name().toLowerCase(Locale.ROOT), verdict.message(), verdict.description()));
            }
            return views;
        });
    }
}
