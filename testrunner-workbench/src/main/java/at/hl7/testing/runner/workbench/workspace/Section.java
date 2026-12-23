package at.hl7.testing.runner.workbench.workspace;

import jakarta.annotation.Nonnull;

/**
 * A list of records under one key of {@code workbench.yml}. A key the workbench does not know is kept as it is when the
 * file is written.
 *
 * @param key  the top-level key
 * @param type the record type of the entries
 * @param <T>  the record type of the entries
 */
public record Section<T>(@Nonnull String key, @Nonnull Class<T> type) {

    public static final Section<ServerProfile> SERVERS = new Section<>("servers", ServerProfile.class);
    public static final Section<IgEntry> IGS = new Section<>("igs", IgEntry.class);
    public static final Section<Suite> SUITES = new Section<>("suites", Suite.class);
    public static final Section<ValidatorProfile> VALIDATORS = new Section<>("validators", ValidatorProfile.class);
    public static final Section<FixtureMark> FIXTURES = new Section<>("fixtures", FixtureMark.class);
}
