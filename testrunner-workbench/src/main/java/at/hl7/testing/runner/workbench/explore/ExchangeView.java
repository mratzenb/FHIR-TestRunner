package at.hl7.testing.runner.workbench.explore;

import jakarta.annotation.Nonnull;

/**
 * A request and the response to it.
 *
 * @param id             the request id of this session, e.g. {@code REQ-0007}; names the exchange in the communication
 *                       log on disk
 * @param serverId       the server it was sent to
 * @param method         the HTTP method
 * @param url            the complete URL
 * @param at             when it was sent, an ISO-8601 instant
 * @param durationMillis time between sending the request and receiving the complete response
 * @param request        the request as sent
 * @param response       the response as received
 */
public record ExchangeView(@Nonnull String id, @Nonnull String serverId, @Nonnull String method, @Nonnull String url,
                           @Nonnull String at, long durationMillis, @Nonnull RequestView request,
                           @Nonnull ResponseView response) {
}
