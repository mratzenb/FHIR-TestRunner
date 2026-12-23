package at.hl7.testing.runner.workbench.author;

import at.hl7.testing.runner.core.engine.TestScriptInspector;
import at.hl7.testing.runner.core.model.FhirVersion;
import at.hl7.testing.runner.core.spi.FhirVersionRegistry;
import at.hl7.testing.runner.workbench.common.WorkbenchException;
import at.hl7.testing.runner.workbench.generator.ArtifactKind;
import at.hl7.testing.runner.workbench.generator.ArtifactNames;
import at.hl7.testing.runner.workbench.suite.SuiteFolders;
import at.hl7.testing.runner.workbench.suite.SuiteUse;
import at.hl7.testing.runner.workbench.suite.Suites;
import at.hl7.testing.runner.workbench.validate.ValidationInput;
import at.hl7.testing.runner.workbench.validate.ValidationView;
import at.hl7.testing.runner.workbench.validate.Validators;
import at.hl7.testing.runner.workbench.workspace.FixtureMark;
import at.hl7.testing.runner.workbench.workspace.Section;
import at.hl7.testing.runner.workbench.workspace.WorkbenchStore;
import jakarta.annotation.Nonnull;
import jakarta.annotation.Nullable;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.TreeSet;

/**
 * The fixtures of a suite – the resources its TestScripts send and compare (ADR-0038): one list of the files of
 * {@code Example_Instances/}, who uses each, whether each is valid against the profiles it claims with the IGs of the suite,
 * and what the author means it to be. Fixtures reach a suite through the same gate whatever their source: they parse, they are
 * validated, and they are written by a visible step; <em>not validated</em> is allowed and shown, a fixture that is invalid
 * though meant to be valid is not written.
 *
 * <p>Who uses what is read from the TestScripts of the suite by the runner's own inspector, so the places are the ones the
 * runner's checks name; nothing is cached, what is listed is what is on disk.
 */
public final class Fixtures {

    private final Suites suites;
    private final SuiteFiles files;
    private final WorkbenchStore store;
    private final Validators validators;
    private final TestScriptChecker checker;
    private final FhirVersionRegistry versions;

    public Fixtures(@Nonnull Suites suites, @Nonnull SuiteFiles files, @Nonnull WorkbenchStore store,
                    @Nonnull Validators validators, @Nonnull TestScriptChecker checker,
                    @Nonnull FhirVersionRegistry versions) {
        this.suites = suites;
        this.files = files;
        this.store = store;
        this.validators = validators;
        this.checker = checker;
        this.versions = versions;
    }

    /**
     * The fixtures of the suite, by file name.
     *
     * @throws WorkbenchException {@code not-found} for a suite that does not exist
     */
    @Nonnull
    public List<FixtureEntry> list(@Nonnull String suite) {
        SuiteUse use = suites.use(suite);
        Map<String, List<FixtureUse>> uses = new LinkedHashMap<>();
        Map<String, TreeSet<String>> versionsOf = new LinkedHashMap<>();
        scan(use, uses, versionsOf);
        List<FixtureEntry> entries = new ArrayList<>();
        for (SuiteFiles.Info info : files.list(use.folders().examples())) {
            entries.add(entry(use.folders(), info, uses.getOrDefault(info.name(), List.of()),
                    versionsOf.getOrDefault(info.name(), new TreeSet<>())));
        }
        return entries;
    }

    /**
     * A fixture with its text.
     *
     * @throws WorkbenchException {@code not-found}, {@code validation} for a name that is no file name
     */
    @Nonnull
    public FixtureDetail read(@Nonnull String suite, @Nonnull String file) {
        SuiteUse use = suites.use(suite);
        existing(file);
        SuiteFiles.Info info = files.info(use.folders().examples(), file)
                .orElseThrow(() -> WorkbenchException.notFound("fixture in the suite '" + suite + "', file", file));
        Map<String, List<FixtureUse>> uses = new LinkedHashMap<>();
        Map<String, TreeSet<String>> versionsOf = new LinkedHashMap<>();
        scan(use, uses, versionsOf);
        String text = files.read(use.folders().examples(), file).orElseThrow();
        return new FixtureDetail(entry(use.folders(), info, uses.getOrDefault(file, List.of()),
                versionsOf.getOrDefault(file, new TreeSet<>())), text, use.folders().writable());
    }

    /**
     * Whether a fixture is a resource and valid against the profiles it claims with the IGs of the suite, read together with
     * what the author means it to be. Nothing is written.
     *
     * @throws WorkbenchException {@code validation} if there is neither a text nor a file
     */
    @Nonnull
    public FixtureCheck check(@Nonnull String suite, @Nonnull CheckFixture request) {
        SuiteUse use = suites.use(suite);
        String file = request.file() == null || request.file().isBlank() ? null : request.file();
        String text = request.text();
        if (text == null) {
            if (file == null) {
                throw WorkbenchException.invalid("Give the text of a fixture, or the name of one of the suite's files");
            }
            existing(file);
            text = files.read(use.folders().examples(), file).orElseThrow(() -> WorkbenchException.notFound(
                    "fixture in the suite '" + suite + "', file", file));
        }
        String format = file != null ? TestScripts.format(file) : TestScripts.sniff(text);
        Mark mark = mark(suite, file, request.expectation(), null);
        return assess(use, file, text, format, version(use.folders(), request.version()), mark.expectation(),
                mark.reason(), true);
    }

    /**
     * What is known about a fixture text that is not (yet) a file of the suite – a draft's artifact –, read as if it were
     * {@code file}: whether it is a resource and, if {@code validate}, whether it is valid against the profiles it claims with
     * the suite's IGs, read together with the expectation. Nothing is written.
     *
     * @param validate whether to ask a validator; without it the state is <em>not validated</em> and nothing is slow
     */
    @Nonnull
    public FixtureCheck checkText(@Nonnull String suite, @Nullable String file, @Nonnull String text,
                                  @Nullable String version, @Nullable String expectation, @Nullable String reason,
                                  boolean validate) {
        SuiteUse use = suites.use(suite);
        String format = file != null ? TestScripts.format(file) : TestScripts.sniff(text);
        return assess(use, file, text, format, version(use.folders(), version), expectation(expectation), reason,
                validate);
    }

    /** Sets what the author means the fixture {@code file} to be, without looking at the file; {@code valid} removes the mark. */
    public void markExpectation(@Nonnull String suite, @Nonnull String file, @Nullable String expectation,
                                @Nullable String reason) {
        setMark(suite, file, expectation(expectation), reason);
    }

    /**
     * Adds a fixture to the suite, or – {@code replace} – replaces the file of that name; after it passed the gate.
     *
     * @throws WorkbenchException {@code validation} for a name that is no fixture name, {@code conflict} if the file exists and
     *                            {@code replace} is not set, {@code check-failed} (nothing is written) if it is no resource or
     *                            is invalid though meant to be valid
     */
    @Nonnull
    public SavedFixture add(@Nonnull String suite, @Nonnull SaveFixture request) {
        String problem = ArtifactNames.problem(ArtifactKind.FIXTURE, request.name());
        if (problem != null) {
            throw WorkbenchException.invalid(problem);
        }
        return save(suite, request.name(), request, request.replace());
    }

    /**
     * Replaces the fixture {@code file} with the text of the editor, after the gate; the text is written as it is.
     *
     * @throws WorkbenchException {@code not-found}, {@code check-failed}
     */
    @Nonnull
    public SavedFixture replace(@Nonnull String suite, @Nonnull String file, @Nonnull SaveFixture request) {
        SuiteFolders folders = suites.folders(suite);
        existing(file);
        if (files.info(folders.examples(), file).isEmpty()) {
            throw WorkbenchException.notFound("fixture in the suite '" + suite + "', file", file);
        }
        return save(suite, file, request, true);
    }

    /** Changes what the author means a fixture to be; {@code valid} removes the mark. */
    @Nonnull
    public FixtureEntry expect(@Nonnull String suite, @Nonnull String file, @Nonnull FixtureExpectation expectation) {
        SuiteFolders folders = suites.folders(suite);
        existing(file);
        if (files.info(folders.examples(), file).isEmpty()) {
            throw WorkbenchException.notFound("fixture in the suite '" + suite + "', file", file);
        }
        String value = expectation(expectation.expectation());
        if (FixtureMark.INVALID.equals(value) && (expectation.reason() == null || expectation.reason().isBlank())) {
            throw WorkbenchException.invalid("Say why the fixture is meant to be invalid: the reason is what a reader of the"
                    + " suite will look for");
        }
        setMark(suite, file, value, expectation.reason());
        return list(suite).stream().filter(e -> e.file().equals(file)).findFirst().orElseThrow();
    }

    /**
     * Deletes a fixture. One that a TestScript uses is a {@code conflict} that names the users, unless {@code force}: the
     * TestScripts then show the load error ("no Example Instance found").
     *
     * @throws WorkbenchException {@code not-found}, {@code conflict}
     */
    public void delete(@Nonnull String suite, @Nonnull String file, boolean force) {
        SuiteUse use = suites.use(suite);
        existing(file);
        if (files.info(use.folders().examples(), file).isEmpty()) {
            throw WorkbenchException.notFound("fixture in the suite '" + suite + "', file", file);
        }
        Map<String, List<FixtureUse>> uses = new LinkedHashMap<>();
        scan(use, uses, new LinkedHashMap<>());
        List<FixtureUse> users = uses.getOrDefault(file, List.of());
        if (!users.isEmpty() && !force) {
            throw WorkbenchException.of(WorkbenchException.Kind.CONFLICT, "The fixture " + file + " is used by "
                    + users.stream().map(FixtureUse::testScript).distinct().toList() + ": deleting it makes them fail with"
                    + " 'No Example Instance found'. Delete it with force if that is meant", users.stream()
                    .map(u -> u.testScript() + " (fixture '" + u.fixtureId() + "'): " + String.join("; ", u.places()))
                    .toList());
        }
        files.delete(use.folders(), use.folders().examples(), file);
        setMark(suite, file, "valid", null);
    }

    // ---- the gate

    private SavedFixture save(String suite, String file, SaveFixture request, boolean replace) {
        SuiteUse use = suites.use(suite);
        SuiteFolders folders = use.folders();
        files.requireWritable(folders);
        String format = file.toLowerCase(Locale.ROOT).endsWith(".xml") ? "xml" : "json";
        boolean exists = files.info(folders.examples(), file).isPresent();
        if (exists && !replace) {
            throw WorkbenchException.conflict("There is a fixture " + file + " in the suite '" + suite + "' already; it is"
                    + " replaced only by a request that names it (replace)");
        }
        if (!format.equals(TestScripts.sniff(request.text()))) {
            throw WorkbenchException.invalid("The file name ends in ." + format + ", the text is "
                    + TestScripts.sniff(request.text()));
        }
        String expectation = expectation(request.expectation());
        if (FixtureMark.INVALID.equals(expectation) && (request.reason() == null || request.reason().isBlank())) {
            throw WorkbenchException.invalid("Say why the fixture is meant to be invalid: the reason is what a reader of the"
                    + " suite will look for");
        }
        FixtureCheck check = assess(use, file, request.text(), format, version(folders, request.version()), expectation,
                request.reason(), true);
        if (!check.savable()) {
            List<String> problems = new ArrayList<>(check.problems());
            problems.addAll(check.findings());
            throw WorkbenchException.of(WorkbenchException.Kind.CHECK_FAILED, "The fixture " + file + " is not written: "
                    + String.join("; ", problems) + ". It can be kept as a draft", problems);
        }
        files.write(folders, folders.examples(), file, request.text(), replace);
        setMark(suite, file, expectation, request.reason());
        return new SavedFixture(file, check);
    }

    /** What is known about a text as a fixture, and what validation says about it. */
    FixtureCheck assess(SuiteUse use, @Nullable String file, String text, String format, FhirVersion version,
                        String expectation, @Nullable String reason, boolean validate) {
        boolean exists = file != null && files.info(use.folders().examples(), file).isPresent();
        ResourceText parsed;
        try {
            parsed = ResourceText.parse(text, format);
        } catch (IllegalArgumentException e) {
            return new FixtureCheck(null, null, List.of(), version.name(), expectation, reason,
                    ValidationView.NOT_VALIDATED, List.of(), List.of(), List.of(e.getMessage()), List.of(), false,
                    exists);
        }
        List<String> notes = new ArrayList<>();
        if (parsed.resourceType() == null) {
            notes.add("It has no resourceType: it is no FHIR resource. That is fine for a body such as a JSON Patch"
                    + " document, but it cannot be validated");
        } else if (file != null && !file.startsWith(parsed.resourceType() + "-")) {
            notes.add("The file name does not start with " + parsed.resourceType() + "-: the runner finds a fixture by the"
                    + " name of its file (<Type>-<id>), so a reference to " + parsed.resourceType() + "/… does not find"
                    + " it");
        }
        List<ValidationView> validations = new ArrayList<>();
        if (!validate) {
            validations.add(ValidationView.notValidated(version.name(), null, List.of(), "Not validated yet"));
        } else if (parsed.resourceType() != null) {
            if (parsed.claims().isEmpty()) {
                validations.add(validators.validate(new ValidationInput(text, version, null, use.folders().name(), null)));
            }
            for (String claim : parsed.claims()) {
                validations.add(validators.validate(new ValidationInput(text, version, claim, use.folders().name(), null)));
            }
        } else {
            validations.add(ValidationView.notValidated(version.name(), null, List.of(), "It is no FHIR resource"));
        }
        String state = validations.stream().anyMatch(ValidationView::isInvalid) ? ValidationView.INVALID
                : validations.stream().allMatch(ValidationView::isValid) ? ValidationView.VALID
                : ValidationView.NOT_VALIDATED;
        List<String> findings = new ArrayList<>();
        boolean meantInvalid = FixtureMark.INVALID.equals(expectation);
        if (ValidationView.INVALID.equals(state) && !meantInvalid) {
            validations.stream().filter(ValidationView::isInvalid).forEach(v -> findings.add("Invalid"
                    + (v.profile() == null ? " against the base specification" : " against " + v.profile()) + ": "
                    + v.issues().stream().filter(i -> i.severity().equals("error") || i.severity().equals("fatal"))
                    .map(i -> i.message() + (i.expression() == null ? "" : " @ " + i.expression())).limit(5).toList()));
        }
        if (ValidationView.VALID.equals(state) && meantInvalid) {
            findings.add("Marked as meant to be invalid (" + (reason == null ? "no reason" : reason) + "), but the validator"
                    + " accepts it: the negative test would not test what it should");
        }
        boolean savable = !(ValidationView.INVALID.equals(state) && !meantInvalid);
        return new FixtureCheck(parsed.resourceType(), parsed.id(), parsed.claims(), version.name(), expectation, reason,
                state, validations, findings, List.of(), notes, savable, exists);
    }

    // ---- scanning and entries

    /** Reads the TestScripts of the suite and records which fixture file each fixture resolves to. */
    private void scan(SuiteUse use, Map<String, List<FixtureUse>> uses, Map<String, TreeSet<String>> versionsOf) {
        Path examples = use.folders().examples();
        for (SuiteFiles.Info info : files.list(use.folders().testScripts())) {
            String text = files.read(use.folders().testScripts(), info.name()).orElse("");
            TestScriptInspector.Inspection inspection = checker.check(use, text, TestScripts.format(info.name()),
                    info.name(), true, null).inspection();
            for (TestScriptInspector.Fixture fixture : inspection.fixtures()) {
                if (fixture.file() == null || !examples.equals(fixture.file().getParent())) {
                    continue;
                }
                String name = fixture.file().getFileName().toString();
                List<String> places = inspection.usesOf(fixture.id()).stream().map(u -> u.where() + ": " + u.element())
                        .toList();
                uses.computeIfAbsent(name, k -> new ArrayList<>()).add(new FixtureUse(info.name(), fixture.id(), places));
                if (inspection.fhirVersion() != null) {
                    versionsOf.computeIfAbsent(name, k -> new TreeSet<>()).add(inspection.fhirVersion().name());
                }
            }
        }
    }

    private FixtureEntry entry(SuiteFolders folders, SuiteFiles.Info info, List<FixtureUse> users,
                               TreeSet<String> usedVersions) {
        String format = TestScripts.format(info.name());
        ResourceText parsed = null;
        List<String> problems = new ArrayList<>();
        try {
            parsed = ResourceText.parse(files.read(folders.examples(), info.name()).orElse(""), format);
            if (parsed.resourceType() == null) {
                problems.add("It has no resourceType: it is no FHIR resource, so it is not validated");
            } else if (!info.name().startsWith(parsed.resourceType() + "-")) {
                problems.add("The file name does not start with the resource type " + parsed.resourceType()
                        + "-: a reference to " + parsed.resourceType() + "/… does not find it");
            }
        } catch (IllegalArgumentException e) {
            problems.add(e.getMessage());
        }
        if (usedVersions.size() > 1) {
            problems.add("Used by TestScripts of FHIR " + String.join(" and ", usedVersions) + ": a fixture is one version;"
                    + " make one per version");
        }
        Mark mark = mark(folders.name(), info.name(), null, null);
        return new FixtureEntry(info.name(), format, parsed == null ? null : parsed.resourceType(),
                parsed == null ? null : parsed.id(), parsed == null ? List.of() : parsed.claims(), mark.expectation(),
                mark.reason(), users, users.isEmpty(), List.copyOf(usedVersions), problems, info.size(), info.modified());
    }

    // ---- expectations and versions

    private record Mark(String expectation, String reason) {
    }

    /** The mark of the file, or what the caller says, or {@code valid}. */
    private Mark mark(String suite, @Nullable String file, @Nullable String given, @Nullable String givenReason) {
        if (given != null && !given.isBlank()) {
            return new Mark(expectation(given), givenReason);
        }
        if (file != null) {
            Optional<FixtureMark> stored = store.list(Section.FIXTURES).stream()
                    .filter(m -> m.suite().equals(suite) && m.file().equals(file)).findFirst();
            if (stored.isPresent()) {
                return new Mark(stored.get().expectation(), stored.get().reason());
            }
        }
        return new Mark("valid", null);
    }

    private void setMark(String suite, String file, String expectation, @Nullable String reason) {
        store.update(document -> {
            List<FixtureMark> marks = new ArrayList<>(document.list(Section.FIXTURES));
            boolean had = marks.removeIf(m -> m.suite().equals(suite) && m.file().equals(file));
            if (FixtureMark.INVALID.equals(expectation)) {
                marks.add(new FixtureMark(suite, file, expectation, reason));
                marks.sort(Comparator.comparing(FixtureMark::suite).thenComparing(FixtureMark::file));
                document.set(Section.FIXTURES, marks);
            } else if (had) {
                document.set(Section.FIXTURES, marks);
            }
            return null;
        });
    }

    private static String expectation(@Nullable String value) {
        if (value == null || value.isBlank() || value.trim().equalsIgnoreCase("valid")) {
            return "valid";
        }
        if (value.trim().equalsIgnoreCase(FixtureMark.INVALID)) {
            return FixtureMark.INVALID;
        }
        throw WorkbenchException.invalid("The expectation is 'valid' or 'invalid', not '" + value + "'");
    }

    /** The version asked for, else the suite's pin, else the newest that has a module. */
    private FhirVersion version(SuiteFolders folders, @Nullable String asked) {
        if (asked != null && !asked.isBlank()) {
            try {
                return FhirVersion.parse(asked);
            } catch (IllegalArgumentException e) {
                throw WorkbenchException.invalid(e.getMessage());
            }
        }
        if (folders.pinned() != null) {
            return folders.pinned();
        }
        return versions.versions().stream().max(Comparator.naturalOrder())
                .orElseThrow(() -> WorkbenchException.invalid("No FHIR version module is available"));
    }

    private static void existing(String file) {
        if (!ArtifactNames.isFile(file)) {
            throw WorkbenchException.invalid("'" + file + "' is no file name of the suite: no folder, letters, digits,"
                    + " '.', '_' and '-', ending in .json or .xml");
        }
    }
}
