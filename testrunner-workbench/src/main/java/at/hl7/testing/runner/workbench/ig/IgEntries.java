package at.hl7.testing.runner.workbench.ig;

import at.hl7.testing.runner.core.config.HttpConfig;
import at.hl7.testing.runner.core.config.PackagesConfig;
import at.hl7.testing.runner.core.ig.ChecksumState;
import at.hl7.testing.runner.core.ig.IgDescription;
import at.hl7.testing.runner.core.ig.IgProfile;
import at.hl7.testing.runner.core.ig.ImplementationGuides;
import at.hl7.testing.runner.core.ig.PackageDependency;
import at.hl7.testing.runner.core.ig.PackageResolver;
import at.hl7.testing.runner.core.model.FhirVersion;
import at.hl7.testing.runner.workbench.common.Identifiers;
import at.hl7.testing.runner.workbench.common.WorkbenchException;
import at.hl7.testing.runner.workbench.workspace.IgEntry;
import at.hl7.testing.runner.workbench.workspace.IgSource;
import at.hl7.testing.runner.workbench.workspace.Section;
import at.hl7.testing.runner.workbench.workspace.Suite;
import at.hl7.testing.runner.workbench.workspace.WorkbenchStore;
import at.hl7.testing.runner.workbench.workspace.Workspace;
import jakarta.annotation.Nonnull;
import jakarta.annotation.Nullable;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * The IGs a person added to test against: entries of the workspace, checked as a run would resolve them, with the
 * profiles they define (ADR-0036). The workbench ships no IG and no profile list; nothing here knows any particular IG.
 *
 * <p>Resolving is the core's ({@link ImplementationGuides}), the same code a run uses: the package cache first, else the
 * configured registry or CI build server, a download verified against the registry's checksum, the dependencies
 * transitively. <em>Resolving downloads</em>, into the package cache that the validator and the IG Publisher share; no
 * other place is written. Thread-safe: resolutions run one after the other.
 */
public final class IgEntries {

    private final Workspace workspace;
    private final WorkbenchStore store;
    private final PackagesConfig packages;
    private final HttpConfig http;
    private final Object resolving = new Object();

    public IgEntries(@Nonnull Workspace workspace, @Nonnull WorkbenchStore store, @Nonnull PackagesConfig packages,
                     @Nonnull HttpConfig http) {
        this.workspace = workspace;
        this.store = store;
        this.packages = packages;
        this.http = http;
    }

    @Nonnull
    public List<IgEntry> list() {
        return store.list(Section.IGS);
    }

    /** @throws WorkbenchException {@code not-found} */
    @Nonnull
    public IgEntry get(@Nonnull String id) {
        return find(list(), id).orElseThrow(() -> WorkbenchException.notFound("IG entry", id));
    }

    /**
     * Adds an entry. An entry without an id gets one made from its name.
     *
     * @throws WorkbenchException {@code validation} for an entry that is not acceptable, {@code conflict} if the id
     *                            exists
     */
    @Nonnull
    public IgEntry create(@Nonnull IgEntry entry) {
        return store.update(document -> {
            List<IgEntry> entries = document.list(Section.IGS);
            String id = entry.id() == null || entry.id().isBlank()
                    ? Identifiers.unique(Identifiers.slug(entry.name() == null ? "" : entry.name()),
                    entries.stream().map(IgEntry::id).toList())
                    : entry.id().trim();
            IgEntry normalized = normalize(entry.withId(id));
            if (find(entries, id).isPresent()) {
                throw WorkbenchException.conflict("There is an IG entry '" + id + "' already");
            }
            entries.add(normalized);
            document.set(Section.IGS, entries);
            return normalized;
        });
    }

    /** Replaces the entry {@code id}; the id cannot change. */
    @Nonnull
    public IgEntry update(@Nonnull String id, @Nonnull IgEntry entry) {
        if (entry.id() != null && !entry.id().isBlank() && !entry.id().equals(id)) {
            throw WorkbenchException.invalid("The id of an IG entry cannot change ('" + id + "' to '" + entry.id()
                    + "'): add a new entry instead");
        }
        return store.update(document -> {
            List<IgEntry> entries = document.list(Section.IGS);
            IgEntry normalized = normalize(entry.withId(id));
            int index = indexOf(entries, id);
            entries.set(index, normalized);
            document.set(Section.IGS, entries);
            return normalized;
        });
    }

    /** @throws WorkbenchException {@code conflict} while a suite uses the entry */
    public void delete(@Nonnull String id) {
        store.update(document -> {
            List<IgEntry> entries = document.list(Section.IGS);
            int index = indexOf(entries, id);
            List<String> users = document.list(Section.SUITES).stream().filter(s -> s.igs().contains(id))
                    .map(Suite::name).toList();
            if (!users.isEmpty()) {
                throw WorkbenchException.conflict("The IG entry '" + id + "' is used by the suite"
                        + (users.size() > 1 ? "s " : " ") + String.join(", ", users) + "; take it out of there first");
            }
            entries.remove(index);
            document.set(Section.IGS, entries);
            return null;
        });
    }

    /** Resolves the entry as a run would and says what was found. */
    @Nonnull
    public IgCheck check(@Nonnull String id) {
        return resolve(id).check();
    }

    /** The profiles the entry defines. */
    @Nonnull
    public List<IgProfileView> profiles(@Nonnull String id) {
        return resolve(id).profiles();
    }

    /** Resolves the entry: what was found, and the profiles it defines. */
    @Nonnull
    public IgView resolve(@Nonnull String id) {
        IgEntry entry = get(id);
        List<Suite> suites = store.list(Section.SUITES);
        return view(entry, describe(entry), suites);
    }

    /**
     * Resolves the IGs of one suite together: each entry once, and what is wrong with them as that suite uses them – an
     * IG that cannot be used, one for another FHIR version than the suite's, a canonical URL two of them define.
     *
     * @param entries the entries, in the order the suite lists them
     * @param version the suite's FHIR version, {@code AUTO} or {@code null} if it is not pinned
     */
    @Nonnull
    public Inspected inspect(@Nonnull List<IgEntry> entries, @Nullable String version) {
        List<Suite> suites = store.list(Section.SUITES);
        List<IgDescription> descriptions = new ArrayList<>();
        List<IgView> views = new ArrayList<>();
        for (IgEntry entry : entries) {
            IgDescription description = describe(entry);
            descriptions.add(description);
            views.add(view(entry, description, suites));
        }
        FhirVersion pin = pin(version);
        return new Inspected(views, ImplementationGuides.suiteProblems(descriptions, pin));
    }

    /**
     * Several IGs resolved for one suite.
     *
     * @param igs      each entry resolved
     * @param problems what is wrong with them together, as the suite uses them
     */
    public record Inspected(@Nonnull List<IgView> igs, @Nonnull List<String> problems) {

        public Inspected {
            igs = List.copyOf(igs);
            problems = List.copyOf(problems);
        }
    }

    /**
     * Resolves entries to use them: each as a run would, one after the other. An entry that cannot be resolved is in the answer
     * with {@code resolved = false} and its problems – the caller says nothing was validated, it never validates with fewer
     * definitions.
     */
    @Nonnull
    public List<UsedIg> use(@Nonnull List<IgEntry> entries) {
        List<UsedIg> used = new ArrayList<>();
        for (IgEntry entry : entries) {
            IgDescription description;
            try {
                description = describe(entry);
            } catch (WorkbenchException e) {
                used.add(new UsedIg(entry.id(), entry.name(), entry.source() == null ? "" : entry.source().text()
                        .orElse(""), null, null, null, List.of(), List.of(), false, List.of(e.getMessage())));
                continue;
            }
            used.add(new UsedIg(entry.id(), entry.name(), description.id(), description.name(), description.version(),
                    description.directory(), description.fhirVersions(),
                    description.profiles().stream().map(IgEntries::profile).toList(), description.resolved(),
                    description.problems()));
        }
        return used;
    }

    /** A folder of definitions read as an IG, as the runner does with a suite's {@code Profiles/} folder. */
    @Nonnull
    public UsedIg useFolder(@Nonnull String id, @Nonnull String name, @Nonnull Path folder) {
        IgDescription description;
        synchronized (resolving) {
            try (ImplementationGuides guides = new ImplementationGuides(packages, http)) {
                description = guides.describe(folder.toAbsolutePath().normalize().toString());
            }
        }
        return new UsedIg(id, name, description.id(), null, null, description.directory(), description.fhirVersions(),
                description.profiles().stream().map(IgEntries::profile).toList(), description.resolved(),
                description.problems());
    }

    private IgDescription describe(IgEntry entry) {
        IgSource named = entry.source();
        if (named == null || named.text().isEmpty()) {
            throw WorkbenchException.invalid("The IG entry '" + entry.id() + "' names no source: a package or a path");
        }
        String source = named.packageId() != null ? named.packageId() : workspace.locate(named.path()).toString();
        synchronized (resolving) {
            try (ImplementationGuides guides = new ImplementationGuides(packages, http)) {
                return guides.describe(source);
            }
        }
    }

    private IgView view(IgEntry entry, IgDescription description, List<Suite> suites) {
        List<String> usedBy = suites.stream().filter(s -> s.igs().contains(entry.id())).map(Suite::name).toList();
        List<String> warnings = new ArrayList<>();
        if (description.resolved()) {
            warnings.addAll(warnings(entry, description, suites));
        }
        List<IgDependencyView> dependencies = description.dependencies().stream().map(IgEntries::dependency).toList();
        List<IgProfileView> profiles = description.profiles().stream().map(IgEntries::profile).toList();
        IgCheck check = new IgCheck(entry.id(), entry.source() == null ? "" : entry.source().text().orElse(""),
                name(description.kind()),
                description.name(), description.requestedVersion(), description.version(),
                description.origin() == null ? null : kebab(description.origin()), kebab(description.checksum()),
                description.moving(), description.isLocalCopy(), description.resolved(), description.date(),
                description.fhirVersions(), dependencies, profiles.size(), description.notIndexed(),
                description.problems(), warnings, usedBy);
        return new IgView(check, profiles);
    }

    private static List<String> warnings(IgEntry entry, IgDescription description, List<Suite> suites) {
        List<String> warnings = new ArrayList<>();
        if (description.checksum() == ChecksumState.ABSENT) {
            warnings.add("No checksum was verified for " + description.id() + ": the registry lists none (CI builds have"
                    + " none), so what was downloaded is trusted as it is");
        }
        if (description.moving()) {
            warnings.add("'" + description.requestedVersion() + "' moves: today it is " + description.version()
                    + (description.date().isEmpty() ? "" : ", built " + description.date())
                    + ". A run records the version it found; name one version to keep results reproducible");
        }
        if (description.isLocalCopy()) {
            warnings.add("A local copy has no version, so it can drift from the IG it was copied from; a package is"
                    + " reproducible, a folder only as far as git is");
        }
        description.dependencies().stream().filter(d -> d.status() == PackageDependency.Status.LEFT_TO_VALIDATOR)
                .forEach(d -> warnings.add("The dependency " + d.name() + "#" + d.version()
                        + " cannot be read as a package and version; the validator takes it as written"));
        FhirVersion declared = entry.fhirVersion() == null ? null : pin(entry.fhirVersion());
        if (declared != null && !description.fhirVersions().isEmpty()
                && description.fhirVersions().stream().noneMatch(v -> is(v, declared))) {
            warnings.add("The entry says FHIR " + declared + ", the IG is for " + String.join(", ",
                    description.fhirVersions()));
        }
        for (Suite suite : suites) {
            FhirVersion pin = pin(suite.fhirVersion());
            if (suite.igs().contains(entry.id()) && pin != null && !description.fhirVersions().isEmpty()
                    && description.fhirVersions().stream().noneMatch(v -> is(v, pin))) {
                warnings.add("The suite " + suite.name() + " is FHIR " + pin + ", the IG is for "
                        + String.join(", ", description.fhirVersions()));
            }
        }
        return warnings;
    }

    private static IgDependencyView dependency(PackageDependency dependency) {
        return new IgDependencyView(dependency.name(), dependency.version(), dependency.requiredBy(),
                kebab(dependency.status()), dependency.resolved() == null ? null : kebab(dependency.resolved().origin()),
                dependency.resolved() == null ? null : kebab(dependency.resolved().checksum()), dependency.problem());
    }

    private static IgProfileView profile(IgProfile profile) {
        return new IgProfileView(profile.url(), profile.id(), profile.name(), profile.type(), profile.kind(),
                profile.derivation(), profile.version(), profile.file());
    }

    private IgEntry normalize(IgEntry entry) {
        List<String> problems = new ArrayList<>();
        if (entry.id() == null || !Identifiers.isValid(entry.id())) {
            problems.add("The id must be letters, digits, '.', '_' and '-' (at most 64 characters)");
        }
        if (entry.name() == null || entry.name().isBlank()) {
            problems.add("The name is required");
        }
        IgSource source = entry.source();
        String packageId = source == null ? null : source.packageId();
        String path = source == null ? null : source.path();
        if ((packageId == null) == (path == null)) {
            problems.add("The source is a package (\"package\": \"name#version\") or a folder or file (\"path\"), not"
                    + " both and not none");
        } else if (packageId != null && !PackageResolver.isPackageId(packageId)) {
            problems.add("'" + packageId + "' is no package id with version: name#version, e.g. example.ig#2.1.0,"
                    + " #2.1.x, #current or #dev (a URL is not accepted)");
        }
        String stored = path;
        if (path != null) {
            try {
                stored = workspace.store(workspace.locate(path));
            } catch (WorkbenchException e) {
                problems.add(e.getMessage() + "; a folder outside the workspace is entered as an absolute path");
            }
        }
        String version = entry.fhirVersion();
        if (version != null) {
            try {
                version = FhirVersion.parse(version).name();
            } catch (IllegalArgumentException e) {
                problems.add(e.getMessage());
            }
        }
        if (!problems.isEmpty()) {
            throw WorkbenchException.invalid(problems);
        }
        return new IgEntry(entry.id(), entry.name().trim(), new IgSource(packageId, stored), version, entry.note());
    }

    private static Optional<IgEntry> find(List<IgEntry> entries, String id) {
        return entries.stream().filter(e -> e.id().equals(id)).findFirst();
    }

    private static int indexOf(List<IgEntry> entries, String id) {
        for (int i = 0; i < entries.size(); i++) {
            if (entries.get(i).id().equals(id)) {
                return i;
            }
        }
        throw WorkbenchException.notFound("IG entry", id);
    }

    /** The FHIR version a suite or entry names; none for {@code AUTO}, an unknown name or nothing. */
    static FhirVersion pin(String text) {
        if (text == null || text.isBlank() || Suite.AUTO.equalsIgnoreCase(text.trim())) {
            return null;
        }
        try {
            return FhirVersion.parse(text);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static boolean is(String versionText, FhirVersion version) {
        try {
            return FhirVersion.parse(versionText) == version;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    private static String name(Enum<?> value) {
        return value.name().toLowerCase(Locale.ROOT);
    }

    private static String kebab(Enum<?> value) {
        return value.name().toLowerCase(Locale.ROOT).replace('_', '-');
    }
}
