package at.hl7.testing.runner.workbench.author;

import jakarta.annotation.Nonnull;

import java.util.List;

/**
 * Whether a profile a TestScript names is defined by an IG of the suite (ADR-0036): a check of authoring, not a surprise of the
 * run, where the assertion {@code validateProfileId} would be an {@code error}. The workbench never rewrites the URL: that would
 * silently change what is tested.
 *
 * @param id          the id {@code validateProfileId} refers to
 * @param canonical   the canonical URL the TestScript names
 * @param status      {@code defined} by an IG of the suite or its profiles folder, {@code undefined} (no IG defines it) or
 *                    {@code no-igs} (the suite has no IG and no profiles folder, so only the validator's own definitions
 *                    count and nothing can be said)
 * @param definedBy   the IGs that define it
 * @param alsoDefined where else a profile with the same name or the same last part of its URL is defined: in an IG of the
 *                    suite under another URL, or in another IG of the workspace
 * @param message     what it means, in a sentence
 */
public record ProfileCoverageView(@Nonnull String id, @Nonnull String canonical, @Nonnull String status,
                                  @Nonnull List<String> definedBy, @Nonnull List<Similar> alsoDefined,
                                  @Nonnull String message) {

    public ProfileCoverageView {
        definedBy = List.copyOf(definedBy);
        alsoDefined = List.copyOf(alsoDefined);
    }

    /**
     * A profile that looks like the one named.
     *
     * @param ig      the IG that defines it
     * @param url     its canonical URL
     * @param name    its name
     * @param inSuite whether the IG is one of the suite's
     */
    public record Similar(@Nonnull String ig, @Nonnull String url, @Nonnull String name, boolean inSuite) {
    }
}
