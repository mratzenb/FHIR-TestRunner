package at.hl7.testing.runner.workbench.workspace;

import jakarta.annotation.Nonnull;
import jakarta.annotation.Nullable;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * A FHIR server to explore and test against: what a run configuration has not – a name, the FHIR version, a note, the
 * last check (ADR-0032). Credentials are references to environment variables, never values.
 *
 * @param id          the stable id, used in URLs; letters, digits, {@code .}, {@code _} and {@code -}
 * @param name        what the UI shows
 * @param baseUrl     the base of the server, e.g. {@code http://localhost:8080/fhir}; {@code http} or {@code https}
 * @param headers     headers sent with every request; a plain value, or a reference {@code ${NAME}} to an environment
 *                    variable, which is required for a header that carries credentials
 * @param oauth2      the client credentials grant, {@code null} for none
 * @param fhirVersion {@code R4} or {@code R5}; found by <em>Check</em> if not set, may be set by hand
 * @param note        a note for people
 * @param lastCheck   the result of the last check; owned by the workbench, ignored when a profile is written
 */
public record ServerProfile(@Nonnull String id, @Nonnull String name, @Nonnull String baseUrl,
                            @Nonnull Map<String, String> headers, @Nullable OAuth2Profile oauth2,
                            @Nullable String fhirVersion, @Nullable String note, @Nullable LastCheck lastCheck) {

    public ServerProfile(@Nonnull String id, @Nonnull String name, @Nonnull String baseUrl,
                         @Nullable Map<String, String> headers, @Nullable OAuth2Profile oauth2,
                         @Nullable String fhirVersion, @Nullable String note, @Nullable LastCheck lastCheck) {
        this.id = id;
        this.name = name;
        this.baseUrl = baseUrl;
        this.headers = headers == null ? Map.of() : inOrder(headers);
        this.oauth2 = oauth2;
        this.fhirVersion = fhirVersion == null || fhirVersion.isBlank() ? null : fhirVersion.trim();
        this.note = note == null || note.isBlank() ? null : note;
        this.lastCheck = lastCheck;
    }

    /** A copy with this id. */
    @Nonnull
    public ServerProfile withId(@Nonnull String newId) {
        return new ServerProfile(newId, name, baseUrl, headers, oauth2, fhirVersion, note, lastCheck);
    }

    /** A copy with this FHIR version. */
    @Nonnull
    public ServerProfile withFhirVersion(@Nullable String newVersion) {
        return new ServerProfile(id, name, baseUrl, headers, oauth2, newVersion, note, lastCheck);
    }

    /** A copy with this result of a check. */
    @Nonnull
    public ServerProfile withLastCheck(@Nullable LastCheck check) {
        return new ServerProfile(id, name, baseUrl, headers, oauth2, fhirVersion, note, check);
    }

    /** Immutable and in the order given, unlike {@link Map#copyOf}, whose order changes with every start of the JVM. */
    private static Map<String, String> inOrder(Map<String, String> headers) {
        Map<String, String> copy = new LinkedHashMap<>();
        headers.forEach((name, value) -> copy.put(Objects.requireNonNull(name), Objects.requireNonNull(value)));
        return Collections.unmodifiableMap(copy);
    }
}
