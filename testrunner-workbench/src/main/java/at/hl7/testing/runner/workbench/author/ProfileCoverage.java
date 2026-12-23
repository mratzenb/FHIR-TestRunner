package at.hl7.testing.runner.workbench.author;

import at.hl7.testing.runner.core.model.ProfileDeclaration;
import at.hl7.testing.runner.workbench.ig.IgEntries;
import at.hl7.testing.runner.workbench.ig.IgProfileView;
import at.hl7.testing.runner.workbench.ig.UsedIg;
import at.hl7.testing.runner.workbench.suite.SuiteUse;
import at.hl7.testing.runner.workbench.workspace.IgEntry;
import jakarta.annotation.Nonnull;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Profile coverage (ADR-0036): for every profile a TestScript declares ({@code TestScript.profile}, what
 * {@code validateProfileId} refers to), is it defined by an IG of the suite? If not, the finding says so, and where a profile
 * with the same name or the same last part of its URL <em>is</em> defined – in an IG of the suite under another URL, or in
 * another IG of the workspace: the case every author meets first, an IG that was republished under another canonical base. It
 * does not rewrite the URL.
 *
 * <p>The IGs of the suite come resolved ({@link SuiteUse}); the other IGs of the workspace are resolved only when a profile
 * is undefined and a hint is wanted, and one that cannot be resolved is left out of the hints.
 */
public final class ProfileCoverage {

    private final IgEntries igEntries;

    public ProfileCoverage(@Nonnull IgEntries igEntries) {
        this.igEntries = igEntries;
    }

    /** The coverage of each profile a TestScript declares, in the order it declares them. */
    @Nonnull
    public List<ProfileCoverageView> of(@Nonnull SuiteUse use, @Nonnull List<ProfileDeclaration> profiles) {
        List<ProfileCoverageView> views = new ArrayList<>();
        List<UsedIg> others = null;
        for (ProfileDeclaration profile : profiles) {
            List<UsedIg> suiteIgs = Stream.concat(use.igs().stream(), Stream.ofNullable(use.profilesFolder())).toList();
            List<String> definedBy = suiteIgs.stream().filter(ig -> defines(ig, profile.canonical()))
                    .map(UsedIg::entryId).toList();
            if (!definedBy.isEmpty()) {
                views.add(new ProfileCoverageView(profile.id(), profile.canonical(), "defined", definedBy, List.of(),
                        "Defined by " + String.join(", ", definedBy)));
                continue;
            }
            if (suiteIgs.isEmpty()) {
                views.add(new ProfileCoverageView(profile.id(), profile.canonical(), "no-igs", List.of(), List.of(),
                        "The suite has no IG and no profiles folder: only the validator's own definitions count, so"
                                + " nothing can be said about " + profile.canonical()));
                continue;
            }
            List<ProfileCoverageView.Similar> similar = new ArrayList<>();
            suiteIgs.forEach(ig -> similar.addAll(similar(ig, profile.canonical(), true)));
            if (others == null) {
                others = otherIgs(use);
            }
            others.forEach(ig -> similar.addAll(similar(ig, profile.canonical(), false)));
            String message = "No IG of the suite defines " + profile.canonical() + ": a run would make validateProfileId an"
                    + " error" + (similar.isEmpty() ? "" : ". A profile with the same name is defined by "
                    + similar.stream().map(s -> s.ig() + " as " + s.url()).distinct().toList()
                    + " – if that is the one meant, change the canonical URL of the TestScript; it is not changed for"
                    + " you");
            views.add(new ProfileCoverageView(profile.id(), profile.canonical(), "undefined", List.of(), similar,
                    message));
        }
        return views;
    }

    private List<UsedIg> otherIgs(SuiteUse use) {
        Set<String> inSuite = Set.copyOf(use.folders().igs());
        List<IgEntry> others = igEntries.list().stream().filter(e -> !inSuite.contains(e.id())).toList();
        return others.isEmpty() ? List.of() : igEntries.use(others).stream().filter(UsedIg::resolved).toList();
    }

    private static boolean defines(UsedIg ig, String canonical) {
        String bare = canonical.contains("|") ? canonical.substring(0, canonical.indexOf('|')) : canonical;
        return ig.profiles().stream().anyMatch(p -> bare.equals(p.url()));
    }

    private static List<ProfileCoverageView.Similar> similar(UsedIg ig, String canonical, boolean inSuite) {
        String last = last(canonical);
        return ig.profiles().stream().filter(p -> p.url() != null && (last(p.url()).equals(last)
                || p.name() != null && p.name().equalsIgnoreCase(last))).limit(5)
                .map(p -> new ProfileCoverageView.Similar(ig.entryId(), p.url(), name(p), inSuite)).toList();
    }

    private static String name(IgProfileView profile) {
        return profile.name() == null ? profile.id() == null ? profile.url() : profile.id() : profile.name();
    }

    private static String last(String url) {
        String bare = url.contains("|") ? url.substring(0, url.indexOf('|')) : url;
        return bare.substring(bare.lastIndexOf('/') + 1).toLowerCase(Locale.ROOT);
    }
}
