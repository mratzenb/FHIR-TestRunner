package at.hl7.testing.runner.workbench.generate;

import at.hl7.testing.runner.core.model.ContentFormat;
import at.hl7.testing.runner.core.model.FhirVersion;
import at.hl7.testing.runner.core.spi.FhirVersionRegistry;
import at.hl7.testing.runner.workbench.author.CheckedTestScript;
import at.hl7.testing.runner.workbench.author.FixtureCheck;
import at.hl7.testing.runner.workbench.author.Fixtures;
import at.hl7.testing.runner.workbench.author.SuiteFiles;
import at.hl7.testing.runner.workbench.author.TestScriptChecker;
import at.hl7.testing.runner.workbench.common.AtomicFiles;
import at.hl7.testing.runner.workbench.common.Identifiers;
import at.hl7.testing.runner.workbench.common.WorkbenchException;
import at.hl7.testing.runner.workbench.generator.Artifact;
import at.hl7.testing.runner.workbench.generator.ArtifactKind;
import at.hl7.testing.runner.workbench.generator.ArtifactNames;
import at.hl7.testing.runner.workbench.generator.GenerationResult;
import at.hl7.testing.runner.workbench.suite.SuiteFolders;
import at.hl7.testing.runner.workbench.suite.SuiteUse;
import at.hl7.testing.runner.workbench.suite.Suites;
import at.hl7.testing.runner.workbench.validate.ValidationInput;
import at.hl7.testing.runner.workbench.validate.ValidationView;
import at.hl7.testing.runner.workbench.validate.Validators;
import at.hl7.testing.runner.workbench.workspace.Workspace;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.Nonnull;
import jakarta.annotation.Nullable;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Drafts (ADR-0034, ADR-0037): what a generation returned, and text the author kept because it did not pass the gates. A draft
 * is a folder in {@code <workspace>/.workbench/drafts/} in the runner's layout – {@code Test_Scripts/}, {@code Example_Instances/}
 * and {@code draft.json} with the provenance – so a reload loses nothing, the runner does not see it, and a TestScript of the
 * draft finds its fixtures among the draft's files first, then in the suite, exactly as it will once saved.
 *
 * <p><b>The same gates for everything that enters a suite.</b> A TestScript reads, passes the runner's checks and is not invalid;
 * a fixture is a resource and is not invalid against the profiles it claims – unless it is meant to be invalid – with the IGs of
 * the suite. <em>Not validated</em> is allowed and shown. A TestScript whose fixture is missing is a problem shown, not a file
 * written. <b>Save to suite</b> checks them all, refuses the whole result if one fails or would overwrite a file that was not
 * named, and writes fixtures before TestScripts. A name a generator proposes is checked by the rules of ADR-0031 before it is
 * shown and is never used as a path.
 *
 * <p>Thread-safe; a draft is read afresh from disk on every call. One whose {@code draft.json} cannot be read is in the list
 * with the reason and can be deleted; it does not keep the others from being used.
 */
public final class Drafts {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss").withZone(ZoneOffset.UTC);

    private final Workspace workspace;
    private final Suites suites;
    private final SuiteFiles files;
    private final TestScriptChecker checker;
    private final Fixtures fixtures;
    private final Validators validators;
    private final FhirVersionRegistry versions;
    private final Clock clock;
    private final AtomicInteger counter = new AtomicInteger();

    public Drafts(@Nonnull Workspace workspace, @Nonnull Suites suites, @Nonnull SuiteFiles files,
                  @Nonnull TestScriptChecker checker, @Nonnull Fixtures fixtures, @Nonnull Validators validators,
                  @Nonnull FhirVersionRegistry versions, @Nonnull Clock clock) {
        this.workspace = workspace;
        this.suites = suites;
        this.files = files;
        this.checker = checker;
        this.fixtures = fixtures;
        this.validators = validators;
        this.versions = versions;
        this.clock = clock;
    }

    // ---- persisted form

    record ArtifactMeta(String id, String kind, String name, String nameNote, String version, String format,
                        String expectation, String reason, List<String> notes) {
    }

    record Meta(String id, String suite, String generator, String generatorVersion, String label, String version,
                Map<String, String> options, Long seed, String target, String createdAt, List<String> notes,
                List<ArtifactMeta> artifacts, String savedAt, List<String> savedFiles) {

        /** The names of the components that every draft has and this one lacks, e.g. after an edit by hand. */
        String missing() {
            Map<String, Object> needed = new LinkedHashMap<>();
            needed.put("id", id);
            needed.put("suite", suite);
            needed.put("generator", generator);
            needed.put("generatorVersion", generatorVersion);
            needed.put("label", label);
            needed.put("version", version);
            needed.put("options", options);
            needed.put("target", target);
            needed.put("createdAt", createdAt);
            needed.put("notes", notes);
            needed.put("artifacts", artifacts);
            needed.put("savedFiles", savedFiles);
            return needed.entrySet().stream().filter(e -> e.getValue() == null).map(Map.Entry::getKey)
                    .collect(Collectors.joining(", "));
        }
    }

    // ---- create

    /**
     * Keeps a result of a generation as a draft, with its provenance. Names are checked, and made safe and unique where they are
     * not; the original is said in {@code nameNote}.
     *
     * @param existingNames the file names in the suite, which a name must not collide with
     */
    @Nonnull
    public DraftView create(@Nonnull String suite, @Nonnull String generator, @Nonnull String generatorVersion,
                            @Nonnull String label, @Nonnull FhirVersion version, @Nonnull Map<String, String> options,
                            @Nullable Long seed, @Nonnull String target, @Nonnull GenerationResult result,
                            @Nonnull Set<String> existingNames) {
        suites.folders(suite);
        String id = newId();
        Set<String> taken = new LinkedHashSet<>(existingNames);
        List<ArtifactMeta> artifacts = new ArrayList<>();
        Map<String, String> contents = new LinkedHashMap<>();
        for (Artifact artifact : result.artifacts()) {
            String name = artifact.name();
            String note = null;
            String problem = ArtifactNames.problem(artifact.kind(), name);
            if (problem != null) {
                name = (artifact.kind() == ArtifactKind.TESTSCRIPT ? "TestScript-generated-" : "Generated-")
                        + artifact.id().replaceAll("[^A-Za-z0-9._-]+", "-") + "." + extension(artifact.format());
                note = "The generator proposed '" + shorten(artifact.name()) + "', which is no acceptable file name ("
                        + problem + "); the file is named " + name;
            }
            String unique = unique(name, taken);
            if (!unique.equals(name) && note == null) {
                note = "The name " + name + " is taken (by the suite or by another artifact of the result); the file is"
                        + " named " + unique;
            }
            taken.add(unique);
            artifacts.add(new ArtifactMeta(artifact.id(), artifact.kind().name().toLowerCase(Locale.ROOT), unique,
                    note, artifact.version().name(), extension(artifact.format()), artifact.expectation().name()
                    .toLowerCase(Locale.ROOT), artifact.expectationReason(), artifact.notes()));
            contents.put(artifact.id(), artifact.content());
        }
        Meta meta = new Meta(id, suite, generator, generatorVersion, label, version.name(), options, seed, target,
                clock.instant().toString(), result.notes(), artifacts, null, List.of());
        write(meta, contents);
        return view(meta, false);
    }

    /**
     * Keeps text as a draft: a TestScript that did not pass the check, a fixture that is not valid yet. Nothing is checked – that
     * is what the draft is for –, and nothing is lost.
     *
     * @throws WorkbenchException {@code validation} for text that is no JSON or XML, a name that is not acceptable, {@code
     *                            not-found} for a suite that does not exist
     */
    @Nonnull
    public DraftView create(@Nonnull NewDraft request) {
        SuiteFolders folders = suites.folders(request.suite());
        if (request.artifacts().isEmpty()) {
            throw WorkbenchException.invalid("A draft needs at least one text");
        }
        FhirVersion version = request.version() == null || request.version().isBlank()
                ? folders.pinned() != null ? folders.pinned() : newest() : parse(request.version());
        List<ArtifactMeta> artifacts = new ArrayList<>();
        Map<String, String> contents = new LinkedHashMap<>();
        Set<String> taken = new LinkedHashSet<>();
        int n = 0;
        for (NewDraft.NewArtifact given : request.artifacts()) {
            n++;
            ArtifactKind kind = kind(given.kind());
            String format = given.content().stripLeading().startsWith("<") ? "xml" : "json";
            String name = given.name() == null || given.name().isBlank() ? null : given.name().trim();
            if (name == null) {
                name = (kind == ArtifactKind.TESTSCRIPT ? "TestScript-draft-" : "Draft-") + n + "." + format;
            }
            String problem = ArtifactNames.problem(kind, name);
            if (problem != null) {
                throw WorkbenchException.invalid(problem);
            }
            if (!name.toLowerCase(Locale.ROOT).endsWith("." + format)) {
                throw WorkbenchException.invalid("The name " + name + " does not end in ." + format + ", as the text is");
            }
            if (!taken.add(name)) {
                throw WorkbenchException.invalid("The name " + name + " is used twice");
            }
            String expectation = given.expectation() == null || given.expectation().isBlank() ? "valid"
                    : given.expectation().trim().toLowerCase(Locale.ROOT);
            if (!expectation.equals("valid") && !expectation.equals("invalid")) {
                throw WorkbenchException.invalid("The expectation is 'valid' or 'invalid', not '" + expectation + "'");
            }
            artifacts.add(new ArtifactMeta("a" + n, kind.name().toLowerCase(Locale.ROOT), name, null, version.name(),
                    format, expectation, given.reason(), List.of()));
            contents.put("a" + n, given.content());
        }
        String label = request.label() == null || request.label().isBlank() ? artifacts.getFirst().name()
                : request.label().trim();
        Meta meta = new Meta(newId(), request.suite(), "manual", "-", label, version.name(), Map.of(), null,
                "text kept by the author", clock.instant().toString(), List.of(), artifacts, null, List.of());
        write(meta, contents);
        return view(meta, false);
    }

    // ---- read

    /** The drafts, newest first. */
    @Nonnull
    public List<DraftSummary> list() {
        return list(null);
    }

    /**
     * The drafts of a suite, newest first; all of them if {@code suite} is {@code null}. A draft that cannot be read is in
     * every list, because its suite is not known.
     */
    @Nonnull
    public List<DraftSummary> list(@Nullable String suite) {
        Path root = root();
        if (!Files.isDirectory(root)) {
            return List.of();
        }
        try (Stream<Path> folders = Files.list(root)) {
            return folders.filter(Files::isDirectory).map(f -> f.getFileName().toString())
                    .filter(this::exists).map(this::summary)
                    .filter(d -> suite == null || d.problem() != null || d.suite().equals(suite))
                    .sorted(Comparator.comparing(DraftSummary::createdAt).reversed()).toList();
        } catch (IOException e) {
            throw WorkbenchException.withCause(WorkbenchException.Kind.WORKSPACE_INVALID, "The drafts cannot be listed: "
                    + e.getMessage(), e);
        }
    }

    private DraftSummary summary(String id) {
        try {
            Meta m = meta(id);
            return new DraftSummary(m.id(), m.suite(), m.generator(), m.label(), m.version(), m.createdAt(),
                    (int) m.artifacts().stream().filter(a -> a.kind().equals("testscript")).count(),
                    (int) m.artifacts().stream().filter(a -> a.kind().equals("fixture")).count(), m.savedAt(), null);
        } catch (WorkbenchException e) {
            return new DraftSummary(id, "", "", "", "", writtenAt(id), 0, 0, null, e.getMessage());
        }
    }

    private String writtenAt(String id) {
        try {
            return Files.getLastModifiedTime(file(id)).toInstant().toString();
        } catch (IOException e) {
            return Instant.EPOCH.toString();
        }
    }

    /**
     * A draft with the state of each artifact.
     *
     * @param validate whether to ask a validator about each artifact, which takes as long as the validator does; without it
     *                 validation is shown as <em>not validated yet</em>
     * @throws WorkbenchException {@code not-found}
     */
    @Nonnull
    public DraftView get(@Nonnull String id, boolean validate) {
        return view(require(id), validate);
    }

    // ---- change

    /**
     * Changes an artifact: the author fixes what did not pass. The name is checked as every name is.
     *
     * @throws WorkbenchException {@code not-found}, {@code validation}
     */
    @Nonnull
    public DraftView update(@Nonnull String id, @Nonnull String artifactId, @Nonnull UpdateArtifact change) {
        Meta meta = require(id);
        ArtifactMeta old = artifact(meta, artifactId);
        ArtifactKind kind = kind(old.kind());
        String content = change.content() != null ? change.content() : content(meta, old);
        String format = content.stripLeading().startsWith("<") ? "xml" : "json";
        String name = change.name() == null || change.name().isBlank() ? old.name() : change.name().trim();
        if (change.content() != null && !format.equals(old.format()) && change.name() == null) {
            name = name.replaceAll("\\.(json|xml)$", "") + "." + format;
        }
        String problem = ArtifactNames.problem(kind, name);
        if (problem != null) {
            throw WorkbenchException.invalid(problem);
        }
        if (!name.toLowerCase(Locale.ROOT).endsWith("." + format)) {
            throw WorkbenchException.invalid("The name " + name + " does not end in ." + format + ", as the text is");
        }
        for (ArtifactMeta other : meta.artifacts()) {
            if (!other.id().equals(artifactId) && other.name().equals(name)) {
                throw WorkbenchException.conflict("The draft has a file " + name + " already");
            }
        }
        String expectation = change.expectation() == null || change.expectation().isBlank() ? old.expectation()
                : change.expectation().trim().toLowerCase(Locale.ROOT);
        if (!expectation.equals("valid") && !expectation.equals("invalid")) {
            throw WorkbenchException.invalid("The expectation is 'valid' or 'invalid', not '" + expectation + "'");
        }
        String reason = change.reason() != null ? change.reason() : old.reason();
        ArtifactMeta changed = new ArtifactMeta(old.id(), old.kind(), name, name.equals(old.name()) ? old.nameNote()
                : null, old.version(), format, expectation, expectation.equals("invalid") ? reason : null, old.notes());
        List<ArtifactMeta> all = new ArrayList<>(meta.artifacts());
        all.replaceAll(a -> a.id().equals(artifactId) ? changed : a);
        Meta updated = new Meta(meta.id(), meta.suite(), meta.generator(), meta.generatorVersion(), meta.label(),
                meta.version(), meta.options(), meta.seed(), meta.target(), meta.createdAt(), meta.notes(), all,
                meta.savedAt(), meta.savedFiles());
        writeArtifact(meta.id(), changed, content);
        writeMeta(updated);
        // last, so that a failure before it loses no text
        deleteRenamed(folder(meta.id(), old).resolve(old.name()), folder(meta.id(), changed).resolve(name));
        return view(updated, false);
    }

    private static void deleteRenamed(Path old, Path renamed) {
        try {
            // the same file for a name that differs only in case, on a file system that ignores it
            if (Files.exists(old) && !Files.isSameFile(old, renamed)) {
                Files.delete(old);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * Throws a draft away, also one that cannot be read; what it was saved as stays in the suite.
     *
     * @throws WorkbenchException {@code not-found}
     */
    public void delete(@Nonnull String id) {
        if (!exists(id)) {
            throw WorkbenchException.notFound("draft", id);
        }
        Path folder = root().resolve(id);
        try (Stream<Path> all = Files.walk(folder)) {
            all.sorted(Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    // ---- save to suite

    /**
     * Writes the whole result into the suite, after every artifact passed the gates: fixtures first, so that no TestScript
     * refers to a file that is not there yet. Nothing is written if one fails, or one would overwrite a file that the request
     * does not name.
     *
     * @throws WorkbenchException {@code check-failed} with what is wrong with each artifact, {@code conflict} for files that
     *                            exist and are not named in {@code replace}, {@code validation} for a name that is not
     *                            acceptable, {@code path-outside-workspace} for a suite outside the workspace
     */
    @Nonnull
    public SavedDraft save(@Nonnull String id, @Nonnull SaveDraft request) {
        Meta meta = require(id);
        SuiteUse use = suites.use(meta.suite());
        SuiteFolders folders = use.folders();
        files.requireWritable(folders);
        Map<String, String> names = new LinkedHashMap<>();
        Set<String> seen = new LinkedHashSet<>();
        for (ArtifactMeta artifact : meta.artifacts()) {
            String name = request.names().getOrDefault(artifact.id(), artifact.name());
            String problem = ArtifactNames.problem(kind(artifact.kind()), name);
            if (problem != null) {
                throw WorkbenchException.invalid(problem);
            }
            if (!name.toLowerCase(Locale.ROOT).endsWith("." + artifact.format())) {
                throw WorkbenchException.invalid("The name " + name + " does not end in ." + artifact.format()
                        + ", as the content does");
            }
            if (!seen.add(name)) {
                throw WorkbenchException.invalid("The name " + name + " is used twice in the result");
            }
            names.put(artifact.id(), name);
        }
        // fixtures of the draft are found under the names they will be written as: a TestScript is checked with them
        Path scratch = scratch(meta, names);
        List<String> problems = new ArrayList<>();
        Map<String, ArtifactView> assessed = new LinkedHashMap<>();
        try {
            for (ArtifactMeta artifact : meta.artifacts()) {
                ArtifactView view = assess(use, meta, artifact, names.get(artifact.id()), content(meta, artifact), true,
                        scratch.resolve("Example_Instances"));
                assessed.put(artifact.id(), view);
                if (!view.savable()) {
                    view.reasons().forEach(r -> problems.add(view.name() + ": " + r));
                }
            }
        } finally {
            deleteQuietly(scratch);
        }
        if (!problems.isEmpty()) {
            throw WorkbenchException.of(WorkbenchException.Kind.CHECK_FAILED, "Nothing is written: "
                    + problems.size() + " problem" + (problems.size() == 1 ? "" : "s") + " in the result. Fix it in the"
                    + " draft", problems);
        }
        List<String> collisions = new ArrayList<>();
        for (ArtifactMeta artifact : meta.artifacts()) {
            String name = names.get(artifact.id());
            Path folder = kind(artifact.kind()) == ArtifactKind.TESTSCRIPT ? folders.testScripts() : folders.examples();
            if (files.info(folder, name).isPresent() && !request.replace().contains(name)) {
                collisions.add(name);
            }
        }
        if (!collisions.isEmpty()) {
            throw WorkbenchException.of(WorkbenchException.Kind.CONFLICT, "Nothing is written: " + collisions
                    + (collisions.size() == 1 ? " is a file" : " are files") + " of the suite '" + meta.suite()
                    + "' already. A file is replaced only by a request that names it (replace)", collisions);
        }
        List<SavedDraft.SavedFile> written = new ArrayList<>();
        List<ArtifactMeta> ordered = Stream.concat(meta.artifacts().stream().filter(a -> a.kind().equals("fixture")),
                meta.artifacts().stream().filter(a -> a.kind().equals("testscript"))).toList();
        for (ArtifactMeta artifact : ordered) {
            String name = names.get(artifact.id());
            ArtifactKind kind = kind(artifact.kind());
            Path folder = kind == ArtifactKind.TESTSCRIPT ? folders.testScripts() : folders.examples();
            boolean replaced = files.info(folder, name).isPresent();
            files.write(folders, folder, name, content(meta, artifact), replaced);
            if (kind == ArtifactKind.FIXTURE) {
                fixtures.markExpectation(meta.suite(), name, artifact.expectation(), artifact.reason());
            }
            written.add(new SavedDraft.SavedFile(artifact.id(), artifact.kind(), name, replaced));
        }
        Meta saved = new Meta(meta.id(), meta.suite(), meta.generator(), meta.generatorVersion(), meta.label(),
                meta.version(), meta.options(), meta.seed(), meta.target(), meta.createdAt(), meta.notes(),
                meta.artifacts(), clock.instant().toString(), written.stream().map(SavedDraft.SavedFile::file).toList());
        writeMeta(saved);
        return new SavedDraft(view(saved, false), written);
    }

    // ---- views

    private DraftView view(Meta meta, boolean validate) {
        SuiteUse use = suites.use(meta.suite());
        List<ArtifactView> artifacts = new ArrayList<>();
        for (ArtifactMeta artifact : meta.artifacts()) {
            artifacts.add(assess(use, meta, artifact, artifact.name(), content(meta, artifact), validate,
                    root().resolve(meta.id()).resolve("Example_Instances")));
        }
        return new DraftView(meta.id(), meta.suite(), meta.generator(), meta.generatorVersion(), meta.label(),
                meta.version(), meta.createdAt(), meta.options(), meta.seed(), meta.target(), meta.notes(), artifacts,
                meta.savedAt(), meta.savedFiles());
    }

    /** The state of one artifact: for the gates, with its fixtures looked for in {@code draftExamples}, then the suite. */
    private ArtifactView assess(SuiteUse use, Meta meta, ArtifactMeta artifact, String name, String content,
                                boolean validate, Path draftExamples) {
        ArtifactKind kind = kind(artifact.kind());
        FhirVersion version = parse(artifact.version());
        boolean exists = files.info(kind == ArtifactKind.TESTSCRIPT ? use.folders().testScripts()
                : use.folders().examples(), name).isPresent();
        List<String> reasons = new ArrayList<>();
        CheckedTestScript check = null;
        ValidationView validation = null;
        FixtureCheck fixture = null;
        boolean savable;
        if (kind == ArtifactKind.TESTSCRIPT) {
            check = checker.check(use, content, artifact.format(), name, exists, draftExamples).view();
            if (!check.passes()) {
                reasons.addAll(check.problems());
            }
            if (validate && check.passes()) {
                validation = validators.validate(new ValidationInput(content, TestScriptChecker.version(check)
                        .orElse(version), null, meta.suite(), null));
                if (validation.isInvalid()) {
                    validation.issues().stream().filter(i -> i.severity().equals("error") || i.severity().equals("fatal"))
                            .forEach(i -> reasons.add("Invalid: " + i.message()));
                }
            }
            savable = reasons.isEmpty();
        } else {
            fixture = fixtures.checkText(meta.suite(), name, content, artifact.version(), artifact.expectation(),
                    artifact.reason(), validate);
            reasons.addAll(fixture.problems());
            if (!fixture.savable()) {
                reasons.addAll(fixture.findings());
            }
            savable = fixture.savable();
        }
        return new ArtifactView(artifact.id(), artifact.kind(), name, artifact.nameNote(), artifact.version(),
                artifact.format(), content, artifact.expectation(), artifact.reason(), artifact.notes(), exists, check,
                validation, fixture, savable, reasons);
    }

    // ---- storage

    private Path root() {
        return workspace.folder().resolve("drafts");
    }

    private Path folder(String draftId, ArtifactMeta artifact) {
        return root().resolve(draftId).resolve(kind(artifact.kind()) == ArtifactKind.TESTSCRIPT ? "Test_Scripts"
                : "Example_Instances");
    }

    private String newId() {
        String id;
        do {
            id = "d-" + STAMP.format(clock.instant()) + "-" + counter.incrementAndGet();
        } while (Files.exists(root().resolve(id)));
        return id;
    }

    private Path file(String id) {
        return root().resolve(id).resolve("draft.json");
    }

    private boolean exists(String id) {
        return Identifiers.isValid(id) && Files.isRegularFile(file(id));
    }

    private Meta require(String id) {
        if (!exists(id)) {
            throw WorkbenchException.notFound("draft", id);
        }
        return meta(id);
    }

    /** The {@code draft.json} of a draft that exists; {@code workspace-invalid} if it cannot be read or is not complete. */
    private Meta meta(String id) {
        Meta meta;
        try {
            meta = JSON.readValue(Files.readString(file(id), StandardCharsets.UTF_8), Meta.class);
        } catch (JsonProcessingException e) {
            throw unreadable(id, e.getOriginalMessage(), e);
        } catch (IOException e) {
            throw unreadable(id, e.getMessage(), e);
        }
        String missing = meta == null ? "everything" : meta.missing();
        if (!missing.isEmpty()) {
            throw unreadable(id, "its draft.json lacks " + missing, null);
        }
        return meta;
    }

    private static WorkbenchException unreadable(String id, String reason, Throwable cause) {
        return WorkbenchException.withCause(WorkbenchException.Kind.WORKSPACE_INVALID, "The draft " + id
                + " cannot be read: " + reason, cause);
    }

    private String content(Meta meta, ArtifactMeta artifact) {
        try {
            return Files.readString(folder(meta.id(), artifact).resolve(artifact.name()), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw WorkbenchException.withCause(WorkbenchException.Kind.WORKSPACE_INVALID, "The draft " + meta.id()
                    + " has lost the file " + artifact.name() + ": " + e.getMessage(), e);
        }
    }

    private void write(Meta meta, Map<String, String> contents) {
        for (ArtifactMeta artifact : meta.artifacts()) {
            writeArtifact(meta.id(), artifact, contents.get(artifact.id()));
        }
        writeMeta(meta);
    }

    private void writeArtifact(String draftId, ArtifactMeta artifact, String content) {
        try {
            AtomicFiles.write(folder(draftId, artifact).resolve(artifact.name()), content);
        } catch (IOException e) {
            throw WorkbenchException.withCause(WorkbenchException.Kind.WORKSPACE_INVALID, "The draft cannot be written: "
                    + e.getMessage(), e);
        }
    }

    private void writeMeta(Meta meta) {
        try {
            AtomicFiles.write(file(meta.id()), JSON.writerWithDefaultPrettyPrinter().writeValueAsString(meta));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        } catch (IOException e) {
            throw WorkbenchException.withCause(WorkbenchException.Kind.WORKSPACE_INVALID, "The draft cannot be written: "
                    + e.getMessage(), e);
        }
    }

    /** The draft's artifacts under the names they would be saved as, so that a TestScript finds its fixtures by them. */
    private Path scratch(Meta meta, Map<String, String> names) {
        try {
            Path scratch = Files.createTempDirectory(workspace.folder().resolve("drafts").resolve(meta.id()), "save-");
            Files.createDirectories(scratch.resolve("Example_Instances"));
            for (ArtifactMeta artifact : meta.artifacts()) {
                if (artifact.kind().equals("fixture")) {
                    Files.writeString(scratch.resolve("Example_Instances").resolve(names.get(artifact.id())),
                            content(meta, artifact), StandardCharsets.UTF_8);
                }
            }
            return scratch;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static void deleteQuietly(Path folder) {
        try (Stream<Path> all = Files.walk(folder)) {
            all.sorted(Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
        } catch (IOException e) {
            // a scratch folder that stays is not a failure; the next draft listing ignores it
        }
    }

    // ---- small things

    private static ArtifactMeta artifact(Meta meta, String id) {
        return meta.artifacts().stream().filter(a -> a.id().equals(id)).findFirst()
                .orElseThrow(() -> WorkbenchException.notFound("artifact of the draft " + meta.id(), id));
    }

    private static ArtifactKind kind(String text) {
        try {
            return ArtifactKind.valueOf(text.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw WorkbenchException.invalid("The kind is 'testscript' or 'fixture', not '" + text + "'");
        }
    }

    private static FhirVersion parse(String text) {
        try {
            return FhirVersion.parse(text);
        } catch (IllegalArgumentException e) {
            throw WorkbenchException.invalid(e.getMessage());
        }
    }

    private FhirVersion newest() {
        return versions.versions().stream().max(Comparator.naturalOrder())
                .orElseThrow(() -> WorkbenchException.invalid("No FHIR version module is available"));
    }

    private static String extension(ContentFormat format) {
        return format == ContentFormat.XML ? "xml" : "json";
    }

    private static String unique(String name, Set<String> taken) {
        if (!taken.contains(name)) {
            return name;
        }
        int dot = name.lastIndexOf('.');
        String stem = name.substring(0, dot);
        String extension = name.substring(dot);
        for (int n = 2; ; n++) {
            String candidate = stem + "-" + n + extension;
            if (!taken.contains(candidate)) {
                return candidate;
            }
        }
    }

    private static String shorten(String text) {
        return text.length() > 60 ? text.substring(0, 60) + "…" : text;
    }
}
