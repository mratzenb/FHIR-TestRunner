package at.hl7.testing.runner.workbench.explore;

import jakarta.annotation.Nonnull;

/**
 * The bytes of an exchange as the communication log wrote them: {@code request.http} and {@code response.http}, with
 * the headers that carry credentials masked.
 *
 * @param id       the request id
 * @param request  the request: request line, headers and body as sent
 * @param response the response: status line, headers and body as received; empty if no response came
 * @param error    why no response came; empty if one did
 */
public record RawExchange(@Nonnull String id, @Nonnull String request, @Nonnull String response,
                          @Nonnull String error) {
}
