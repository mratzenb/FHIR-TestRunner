package at.hl7.testing.runner.workbench.explore;

import jakarta.annotation.Nonnull;
import jakarta.annotation.Nullable;

/**
 * An assertion to preview on an exchange: what would the runner decide (ADR-0034)?
 *
 * @param exchangeId the exchange of this session the assertion is about
 * @param assertion  the assertion as JSON, as it is written in a TestScript of {@code version} –
 *                   {@code TestScript.test.action.assert}, e.g. {@code {"response": "okay"}} – so what is tried here is
 *                   what can be pasted into the TestScript
 * @param version    {@code R4} or {@code R5}, the version of the TestScript the assertion is for; the version of the
 *                   exchange's server, else the newest available, if absent
 */
public record PreviewRequest(@Nonnull String exchangeId, @Nonnull String assertion, @Nullable String version) {
}
