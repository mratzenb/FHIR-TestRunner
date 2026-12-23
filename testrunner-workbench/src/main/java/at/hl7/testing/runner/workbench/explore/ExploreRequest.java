package at.hl7.testing.runner.workbench.explore;

import jakarta.annotation.Nonnull;
import jakarta.annotation.Nullable;

import java.util.Map;

/**
 * A request to send to a configured server (ADR-0030, ADR-0031): a server and a path relative to its base – never a URL.
 *
 * @param serverId the id of the server profile
 * @param method   the HTTP method: {@code GET}, {@code POST}, {@code PUT}, {@code PATCH}, {@code DELETE}, {@code HEAD},
 *                 {@code OPTIONS}
 * @param path     relative to the server's base, e.g. {@code Patient?name=Muster} or {@code metadata}; a link of a paged
 *                 bundle is accepted if it is below the base of that server
 * @param headers  headers that replace those of the server profile of the same name; may be {@code null}
 * @param body     the body, for {@code POST}, {@code PUT} and {@code PATCH}; may be {@code null}
 * @param accept   the {@code Accept} header, a shorthand for it in {@code headers}; {@code application/fhir+json} if
 *                 neither names one; may be {@code null}
 */
public record ExploreRequest(@Nonnull String serverId, @Nonnull String method, @Nonnull String path,
                             @Nullable Map<String, String> headers, @Nullable String body, @Nullable String accept) {
}
