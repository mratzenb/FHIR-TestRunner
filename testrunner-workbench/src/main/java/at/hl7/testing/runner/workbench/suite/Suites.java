package at.hl7.testing.runner.workbench.suite;

import at.hl7.testing.runner.core.model.FhirVersion;
import at.hl7.testing.runner.workbench.common.Identifiers;
import at.hl7.testing.runner.workbench.common.WorkbenchException;
import at.hl7.testing.runner.workbench.ig.IgEntries;
import at.hl7.testing.runner.workbench.ig.IgView;
import at.hl7.testing.runner.workbench.ig.UsedIg;
import at.hl7.testing.runner.workbench.workspace.IgEntry;
import at.hl7.testing.runner.workbench.workspace.Section;
import at.hl7.testing.runner.workbench.workspace.ServerProfile;
import at.hl7.testing.runner.workbench.workspace.Suite;
import at.hl7.testing.runner.workbench.workspace.WorkbenchStore;
import at.hl7.testing.runner.workbench.workspace.Workspace;
import jakarta.annotation.Nonnull;
import jakarta.annotation.Nullable;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The suites in use: folders of TestScripts with the IGs they are validated against and the server they run against
 * (ADR-0032, ADR-0036). A suite names the IG entries it uses; they become {@code suites[n].igs} of the run
 * configuration. Reading or writing the TestScripts of a suite is authoring, not part of this service.
 */
public final class Suites {

    /** How long the IGs of a suite stay resolved for authoring and validation. */
    static final Duration KEEP = Duration.ofSeconds(30);

    /** The highest destination index a suite maps to a server: a TestScript for more servers than this is not a test of a person. */
    static final int MAX_DESTINATION = 20;

    private final Workspace workspace;
    private final WorkbenchStore store;
    private final IgEntries igEntries;
    private final Clock clock;
    private final Map<String, Kept> kept = new ConcurrentHashMap<>();

    public Suites(@Nonnull Workspace workspace, @Nonnull WorkbenchStore store, @Nonnull IgEntries igEntries) {
        this(workspace, store, igEntries, Clock.systemUTC());
    }

    public Suites(@Nonnull Workspace workspace, @Nonnull WorkbenchStore store, @Nonnull IgEntries igEntries,
                  @Nonnull Clock clock) {
        this.workspace = workspace;
        this.store = store;
        this.igEntries = igEntries;
        this.clock = clock;
    }

    private record Kept(Instant at, SuiteUse use, String key) {
    }

    /**
     * Where the files of the suite are.
     *
     * @throws WorkbenchException {@code not-found}
     */
    @Nonnull
    public SuiteFolders folders(@Nonnull String name) {
        return folders(find(store.list(Section.SUITES), name)
                .orElseThrow(() -> WorkbenchException.notFound("suite", name)));
    }

    /**
     * The suite as authoring and validation use it: its folders and its IGs resolved as a run would. The answer is kept for
     * {@link #KEEP} as long as the suite and the entries it uses do not change, so that typing does not resolve the IGs
     * again on every pause; an IG that could not be resolved is resolved again the next time.
     *
     * @throws WorkbenchException {@code not-found}
     */
    @Nonnull
    public SuiteUse use(@Nonnull String name) {
        Suite suite = find(store.list(Section.SUITES), name)
                .orElseThrow(() -> WorkbenchException.notFound("suite", name));
        List<IgEntry> entries = store.list(Section.IGS);
        List<IgEntry> used = new ArrayList<>();
        for (String id : suite.igs()) {
            entries.stream().filter(e -> e.id().equals(id)).findFirst().ifPresent(used::add);
        }
        String key = name + "|" + suite.fhirVersion() + "|" + used;
        Kept cached = kept.get(name);
        Instant now = clock.instant();
        if (cached != null && cached.key().equals(key) && Duration.between(cached.at(), now).compareTo(KEEP) < 0) {
            return cached.use();
        }
        List<UsedIg> igs = igEntries.use(used);
        List<String> problems = new ArrayList<>(igEntries.inspect(used, suite.fhirVersion()).problems());
        for (String id : suite.igs()) {
            if (used.stream().noneMatch(e -> e.id().equals(id))) {
                problems.add("The suite lists the IG entry '" + id + "', which does not exist");
            }
        }
        SuiteFolders folders = folders(suite);
        UsedIg profilesFolder = Files.isDirectory(folders.profiles())
                ? igEntries.useFolder("profiles-folder", "Profiles folder of the suite", folders.profiles()) : null;
        SuiteUse use = new SuiteUse(folders, igs, profilesFolder, problems);
        if (igs.stream().allMatch(UsedIg::resolved)) {
            kept.put(name, new Kept(now, use, key));
        } else {
            kept.remove(name);
        }
        return use;
    }

    private SuiteFolders folders(Suite suite) {
        Path root = workspace.locate(suite.path());
        boolean writable = !Path.of(suite.path()).isAbsolute();
        FhirVersion pinned = null;
        if (!Suite.AUTO.equalsIgnoreCase(suite.fhirVersion())) {
            pinned = FhirVersion.parse(suite.fhirVersion());
        }
        return new SuiteFolders(suite.name(), root, Files.isDirectory(root), writable, root.resolve("Test_Scripts"),
                root.resolve("Example_Instances"), root.resolve("Profiles"), pinned, suite.igs());
    }

    @Nonnull
    public List<SuiteView> list() {
        return store.list(Section.SUITES).stream().map(this::view).toList();
    }

    /** @throws WorkbenchException {@code not-found} */
    @Nonnull
    public SuiteView get(@Nonnull String name) {
        return view(find(store.list(Section.SUITES), name)
                .orElseThrow(() -> WorkbenchException.notFound("suite", name)));
    }

    /**
     * Adds a suite; one without a name gets the name of its folder.
     *
     * @throws WorkbenchException {@code validation} for a suite that is not acceptable, {@code conflict} if the name
     *                            exists
     */
    @Nonnull
    public SuiteView create(@Nonnull Suite suite) {
        return store.update(document -> {
            List<Suite> suites = document.list(Section.SUITES);
            String name = suite.name() == null || suite.name().isBlank() ? nameOf(suite.path()) : suite.name().trim();
            Suite normalized = normalize(new Suite(name, suite.path(), suite.fhirVersion(), suite.igs(),
                    suite.server(), suite.note(), suite.fhirServers()), document.list(Section.IGS),
                    document.list(Section.SERVERS));
            if (find(suites, name).isPresent()) {
                throw WorkbenchException.conflict("There is a suite '" + name + "' already");
            }
            suites.add(normalized);
            document.set(Section.SUITES, suites);
            return view(normalized);
        });
    }

    /** Replaces the suite {@code name}; the name cannot change. */
    @Nonnull
    public SuiteView update(@Nonnull String name, @Nonnull Suite suite) {
        if (suite.name() != null && !suite.name().isBlank() && !suite.name().equals(name)) {
            throw WorkbenchException.invalid("The name of a suite cannot change ('" + name + "' to '" + suite.name()
                    + "'): add a new suite instead");
        }
        return store.update(document -> {
            List<Suite> suites = document.list(Section.SUITES);
            int index = indexOf(suites, name);
            Suite normalized = normalize(new Suite(name, suite.path(), suite.fhirVersion(), suite.igs(),
                    suite.server(), suite.note(), suite.fhirServers()), document.list(Section.IGS),
                    document.list(Section.SERVERS));
            suites.set(index, normalized);
            document.set(Section.SUITES, suites);
            return view(normalized);
        });
    }

    public void delete(@Nonnull String name) {
        store.update(document -> {
            List<Suite> suites = document.list(Section.SUITES);
            suites.remove(indexOf(suites, name));
            document.set(Section.SUITES, suites);
            return null;
        });
    }

    /** The IGs of the suite, resolved as a run would. */
    @Nonnull
    public SuiteIgs igs(@Nonnull String name) {
        Suite suite = find(store.list(Section.SUITES), name)
                .orElseThrow(() -> WorkbenchException.notFound("suite", name));
        return resolved(suite);
    }

    /**
     * Replaces the IGs of the suite and answers with what resolving them found. IGs that cannot be resolved are bound
     * as well: the suite then shows the problem, and does not run, as in the runner.
     *
     * @param ids the ids of IG entries, in the order the suite uses them
     * @throws WorkbenchException {@code validation} for an id that no entry has, or one listed twice
     */
    @Nonnull
    public SuiteIgs setIgs(@Nonnull String name, @Nonnull List<String> ids) {
        Suite updated = store.update(document -> {
            List<Suite> suites = document.list(Section.SUITES);
            int index = indexOf(suites, name);
            List<String> problems = igProblems(ids, document.list(Section.IGS));
            if (!problems.isEmpty()) {
                throw WorkbenchException.invalid(problems);
            }
            Suite changed = suites.get(index).withIgs(ids);
            suites.set(index, changed);
            document.set(Section.SUITES, suites);
            return changed;
        });
        return resolved(updated);
    }

    /** The suites that run against the server {@code serverId}: as their server, or for a destination of their TestScripts. */
    @Nonnull
    public List<SuiteView> usingServer(@Nonnull String serverId) {
        return list().stream().filter(s -> serverId.equals(s.server()) || s.fhirServers().containsValue(serverId))
                .toList();
    }

    private SuiteIgs resolved(Suite suite) {
        List<IgEntry> entries = store.list(Section.IGS);
        List<IgEntry> found = new ArrayList<>();
        List<String> problems = new ArrayList<>();
        for (String id : suite.igs()) {
            Optional<IgEntry> entry = entries.stream().filter(e -> e.id().equals(id)).findFirst();
            if (entry.isEmpty()) {
                problems.add("The suite lists the IG entry '" + id + "', which does not exist");
            } else {
                found.add(entry.get());
            }
        }
        IgEntries.Inspected inspected = igEntries.inspect(found, suite.fhirVersion());
        problems.addAll(inspected.problems());
        Map<String, IgView> views = new HashMap<>();
        for (int i = 0; i < found.size(); i++) {
            views.put(found.get(i).id(), inspected.igs().get(i));
        }
        List<SuiteIg> igs = new ArrayList<>();
        for (String id : suite.igs()) {
            IgView view = views.get(id);
            igs.add(new SuiteIg(id, view == null ? null : entryOf(found, id), view == null ? null : view.check()));
        }
        return new SuiteIgs(suite.name(), suite.fhirVersion(), igs, problems, cost(suite));
    }

    private static IgEntry entryOf(List<IgEntry> entries, String id) {
        return entries.stream().filter(e -> e.id().equals(id)).findFirst().orElseThrow();
    }

    private static String cost(Suite suite) {
        if (suite.igs().isEmpty()) {
            return null;
        }
        String version = Suite.AUTO.equalsIgnoreCase(suite.fhirVersion()) ? "the FHIR version of each TestScript"
                : "FHIR " + suite.fhirVersion();
        return "A run validates this suite with a managed validator for " + version + " with " + suite.igs().size()
                + (suite.igs().size() == 1 ? " IG" : " IGs") + ". It starts the first time (5-7 s, about 1 GB; the first"
                + " validation on a cold package cache runs alone), and another list of IGs is another validator";
    }

    private SuiteView view(Suite suite) {
        boolean exists = false;
        if (suite.path() != null && !suite.path().isBlank()) {
            try {
                exists = Files.isDirectory(workspace.locate(suite.path()));
            } catch (WorkbenchException e) {
                exists = false;
            }
        }
        boolean writable = suite.path() != null && !suite.path().isBlank() && !Path.of(suite.path()).isAbsolute();
        return new SuiteView(suite.name(), suite.path() == null ? "" : suite.path(), exists, writable,
                suite.fhirVersion(), suite.igs(), suite.server(), suite.note(), suite.fhirServers());
    }

    private Suite normalize(Suite suite, List<IgEntry> igEntries, List<ServerProfile> servers) {
        List<String> problems = new ArrayList<>();
        if (!Identifiers.isValid(suite.name())) {
            problems.add("The name must be letters, digits, '.', '_' and '-' (at most 64 characters)");
        }
        String stored = suite.path();
        if (stored == null || stored.isBlank()) {
            problems.add("The path of the suite's folder is required");
        } else {
            try {
                stored = workspace.store(workspace.locate(stored));
            } catch (WorkbenchException e) {
                problems.add(e.getMessage() + "; a folder outside the workspace is entered as an absolute path");
            }
        }
        String version = suite.fhirVersion();
        if (!Suite.AUTO.equalsIgnoreCase(version)) {
            try {
                version = FhirVersion.parse(version).name();
            } catch (IllegalArgumentException e) {
                problems.add(e.getMessage() + " (or AUTO)");
            }
        } else {
            version = Suite.AUTO;
        }
        problems.addAll(igProblems(suite.igs(), igEntries));
        if (suite.server() != null && servers.stream().noneMatch(s -> s.id().equals(suite.server()))) {
            problems.add("There is no server '" + suite.server() + "'");
        }
        suite.fhirServers().forEach((index, id) -> {
            if (index < 1 || index > MAX_DESTINATION) {
                problems.add("A destination is a number from 1 to " + MAX_DESTINATION + " (TestScript.destination), not "
                        + index);
            } else if (servers.stream().noneMatch(s -> s.id().equals(id))) {
                problems.add("There is no server '" + id + "' for destination " + index);
            }
        });
        if (!problems.isEmpty()) {
            throw WorkbenchException.invalid(problems);
        }
        return new Suite(suite.name(), stored, version, suite.igs(), suite.server(), suite.note(), suite.fhirServers());
    }

    private static List<String> igProblems(List<String> ids, List<IgEntry> entries) {
        List<String> problems = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (String id : ids) {
            if (entries.stream().noneMatch(e -> e.id().equals(id))) {
                problems.add("There is no IG entry '" + id + "'");
            } else if (!seen.add(id)) {
                problems.add("The IG entry '" + id + "' is listed twice");
            }
        }
        return problems;
    }

    private static String nameOf(String path) {
        if (path == null || path.isBlank()) {
            return "";
        }
        Path last = Path.of(path.trim()).getFileName();
        return last == null ? "" : last.toString().toLowerCase(Locale.ROOT);
    }

    private static Optional<Suite> find(List<Suite> suites, String name) {
        return suites.stream().filter(s -> s.name().equals(name)).findFirst();
    }

    private static int indexOf(List<Suite> suites, String name) {
        for (int i = 0; i < suites.size(); i++) {
            if (suites.get(i).name().equals(name)) {
                return i;
            }
        }
        throw WorkbenchException.notFound("suite", name);
    }
}
