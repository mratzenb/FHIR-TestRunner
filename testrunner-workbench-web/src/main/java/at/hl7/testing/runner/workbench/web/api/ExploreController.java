package at.hl7.testing.runner.workbench.web.api;

import at.hl7.testing.runner.workbench.explore.EvaluationRequest;
import at.hl7.testing.runner.workbench.explore.EvaluationView;
import at.hl7.testing.runner.workbench.explore.ExchangeView;
import at.hl7.testing.runner.workbench.explore.Explorer;
import at.hl7.testing.runner.workbench.explore.ExploreRequest;
import at.hl7.testing.runner.workbench.explore.PreviewRequest;
import at.hl7.testing.runner.workbench.explore.PreviewView;
import at.hl7.testing.runner.workbench.explore.RawExchange;
import jakarta.annotation.Nonnull;
import jakarta.annotation.Nullable;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;

/**
 * Exploring a server (ADR-0030): send a request to a configured server, see the exchange, evaluate an expression on its
 * body, preview an assertion. Requests go only to configured servers, by a path relative to the base (ADR-0031).
 */
@RestController
@RequestMapping("/api/v1/explore")
class ExploreController {

    private final Explorer explorer;

    ExploreController(@Nonnull Explorer explorer) {
        this.explorer = explorer;
    }

    /**
     * An assertion to preview.
     *
     * @param exchangeId the exchange of this session the assertion is about
     * @param assertion  the assertion as a JSON object, as {@code TestScript.test.action.assert} is written in the
     *                   version
     * @param version    {@code R4} or {@code R5}; the version of the exchange's server, else the newest, if absent
     */
    record AssertionPreviewBody(@Nonnull String exchangeId, @Nonnull JsonNode assertion, @Nullable String version) {
    }

    @PostMapping("/requests")
    @Nonnull
    ExchangeView send(@RequestBody @Nonnull ExploreRequest request) {
        return explorer.send(request);
    }

    @GetMapping("/exchanges/{id}")
    @Nonnull
    ExchangeView exchange(@PathVariable @Nonnull String id) {
        return explorer.exchange(id);
    }

    @GetMapping("/exchanges/{id}/raw")
    @Nonnull
    RawExchange raw(@PathVariable @Nonnull String id) {
        return explorer.raw(id);
    }

    @PostMapping("/evaluations")
    @Nonnull
    EvaluationView evaluate(@RequestBody @Nonnull EvaluationRequest request) {
        return explorer.evaluate(request);
    }

    @PostMapping("/assertion-previews")
    @Nonnull
    PreviewView preview(@RequestBody @Nonnull AssertionPreviewBody body) {
        return explorer.preview(new PreviewRequest(body.exchangeId(), body.assertion().toString(), body.version()));
    }
}
