package at.hl7.testing.runner.core.spi;

import jakarta.annotation.Nonnull;
import jakarta.annotation.Nullable;

import java.time.Instant;

/**
 * What a valid {@code TestScript} resource needs that the version-neutral model leaves out, because the runner does not
 * execute it: the publication {@code status}, a {@code date}, a {@code description}, the {@code publisher}, and a default
 * {@code url} and {@code name} for a draft that has none. Given to {@link FhirVersionSupport#writeTestScript}.
 *
 * @param status      the publication status: {@code draft}, {@code active}, {@code retired} or {@code unknown};
 *                    {@code draft} if not given
 * @param date        {@code TestScript.date}, {@code null} to leave it out
 * @param description {@code TestScript.description}, e.g. that and from what the TestScript was generated; {@code null}
 *                    to leave it out
 * @param publisher   {@code TestScript.publisher}, {@code null} to leave it out
 * @param url         the {@code TestScript.url} to write if the model has none (the canonical URL of a new TestScript)
 * @param name        the {@code TestScript.name} to write if the model has none; a computer friendly name
 */
public record AuthoringInfo(@Nonnull String status, @Nullable Instant date, @Nullable String description,
                            @Nullable String publisher, @Nullable String url, @Nullable String name) {

    public AuthoringInfo(@Nullable String status, @Nullable Instant date, @Nullable String description,
                         @Nullable String publisher, @Nullable String url, @Nullable String name) {
        this.status = status == null || status.isBlank() ? "draft" : status.trim();
        this.date = date;
        this.description = description;
        this.publisher = publisher;
        this.url = url;
        this.name = name;
    }

    /** A {@code draft} with nothing else; the model has to bring its own {@code url} and {@code name}. */
    @Nonnull
    public static AuthoringInfo draft() {
        return new AuthoringInfo(null, null, null, null, null, null);
    }

    /** A copy with this status. */
    @Nonnull
    public AuthoringInfo withStatus(@Nonnull String newStatus) {
        return new AuthoringInfo(newStatus, date, description, publisher, url, name);
    }

    /** A copy with this date. */
    @Nonnull
    public AuthoringInfo withDate(@Nullable Instant newDate) {
        return new AuthoringInfo(status, newDate, description, publisher, url, name);
    }

    /** A copy with this description. */
    @Nonnull
    public AuthoringInfo withDescription(@Nullable String newDescription) {
        return new AuthoringInfo(status, date, newDescription, publisher, url, name);
    }

    /** A copy with this publisher. */
    @Nonnull
    public AuthoringInfo withPublisher(@Nullable String newPublisher) {
        return new AuthoringInfo(status, date, description, newPublisher, url, name);
    }

    /** A copy with this default url and name. */
    @Nonnull
    public AuthoringInfo withIdentity(@Nullable String newUrl, @Nullable String newName) {
        return new AuthoringInfo(status, date, description, publisher, newUrl, newName);
    }
}
