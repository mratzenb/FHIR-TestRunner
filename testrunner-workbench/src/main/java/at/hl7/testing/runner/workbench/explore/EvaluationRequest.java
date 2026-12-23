package at.hl7.testing.runner.workbench.explore;

import jakarta.annotation.Nonnull;
import jakarta.annotation.Nullable;

/**
 * An expression or path to evaluate on a body, as an assertion or a variable of a TestScript does (ADR-0030). The body is
 * the one of an exchange of this session, or a text that is given.
 *
 * @param exchangeId  the exchange whose body is used; none if {@code body} is given
 * @param target      {@code response} (default) or {@code request}: which body of the exchange
 * @param body        a body as text, if there is no exchange
 * @param contentType its media type, e.g. {@code application/fhir+json}; the format is taken from the content if absent
 * @param kind        {@code fhirpath}, {@code jsonpath} or {@code xpath}
 * @param expression  the expression or path
 * @param version     {@code R4} or {@code R5}, which FHIRPath engine to use; the version of the exchange's server, else
 *                    the newest available, if absent
 */
public record EvaluationRequest(@Nullable String exchangeId, @Nullable String target, @Nullable String body,
                                @Nullable String contentType, @Nonnull String kind, @Nonnull String expression,
                                @Nullable String version) {
}
