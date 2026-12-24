package at.hl7.testing.runner.workbench.author;

import at.hl7.testing.runner.core.model.FhirVersion;
import at.hl7.testing.runner.workbench.common.WorkbenchException;
import at.hl7.testing.runner.workbench.suite.SuiteFolders;
import at.hl7.testing.runner.workbench.suite.SuiteUse;
import at.hl7.testing.runner.workbench.suite.Suites;
import at.hl7.testing.runner.workbench.validate.ValidationInput;
import at.hl7.testing.runner.workbench.validate.ValidationView;
import at.hl7.testing.runner.workbench.validate.Validators;
import at.hl7.testing.runner.workbench.generator.ArtifactNames;
import jakarta.annotation.Nonnull;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * The TestScripts of a suite: list, read, check, validate, add, edit and delete (ADR-0034). A TestScript is a file in the suite's
 * {@code Test_Scripts/}; the workbench reads and writes only there, under the rules of ADR-0031 ({@link SuiteFiles}).
 *
 * <p><b>The same gates for everything that enters a suite</b> – this service for what is added or edited, the draft service for
 * what is generated: the text is read by the version module, checked by the runner's own checks and validated against the
 * specification. A TestScript that does not pass the check, or that the validator calls invalid, is <em>not written</em>
 * ({@code check-failed}); it can be kept as a draft. One that could not be validated is written and shown as <em>not
 * validated</em>, never as valid. A profile that no IG of the suite defines is shown and does not keep the file out: the author
 * may be about to add the IG. The text is written as it is – never through the model, which would delete what the runner
 * ignores.
 */
public final class TestScripts {

    private final Suites suites;
    private final SuiteFiles files;
    private final TestScriptChecker checker;
    private final Validators validators;

    public TestScripts(@Nonnull Suites suites, @Nonnull SuiteFiles files, @Nonnull TestScriptChecker checker,
                       @Nonnull Validators validators) {
        this.suites = suites;
        this.files = files;
        this.checker = checker;
        this.validators = validators;
    }

    /** A JSON or XML file of the workspace, read to be added to a suite; nothing is written. */
    @Nonnull
    public ImportedFile importFile(@Nonnull String workspacePath) {
        return files.readInWorkspace(workspacePath);
    }

    /** The checker, for the services that check TestScripts too. */
    @Nonnull
    public TestScriptChecker checker() {
        return checker;
    }

    /**
     * The TestScript files of the suite, each read and checked, by file name.
     *
     * @throws WorkbenchException {@code not-found} for a suite that does not exist
     */
    @Nonnull
    public List<TestScriptEntry> list(@Nonnull String suite) {
        SuiteUse use = suites.use(suite);
        List<TestScriptEntry> entries = new ArrayList<>();
        for (SuiteFiles.Info info : files.list(use.folders().testScripts())) {
            String text = files.read(use.folders().testScripts(), info.name()).orElse("");
            CheckedTestScript checked = checker.check(use, text, format(info.name()), info.name(), true, null).view();
            entries.add(new TestScriptEntry(info.name(), checked.state(), checked.name(), checked.url(),
                    checked.version(), checked.tests(), checked.destinations(), checked.problems().size(),
                    checked.warnings().size() + checked.readWarnings().size(),
                    checked.problems().isEmpty() ? null : checked.problems().getFirst(), info.size(), info.modified()));
        }
        return entries;
    }

    /**
     * The file as it is.
     *
     * @throws WorkbenchException {@code not-found}, {@code validation} for a name that is no file name
     */
    @Nonnull
    public TestScriptFile read(@Nonnull String suite, @Nonnull String file) {
        SuiteFolders folders = suites.folders(suite);
        existingName(file);
        SuiteFiles.Info info = files.info(folders.testScripts(), file)
                .orElseThrow(() -> WorkbenchException.notFound("TestScript in the suite '" + suite + "', file", file));
        String text = files.read(folders.testScripts(), file).orElseThrow();
        return new TestScriptFile(file, format(file), text, info.size(), info.modified(), folders.writable());
    }

    /**
     * Reads and checks a TestScript: a text as it is being written, or a file of the suite.
     *
     * @throws WorkbenchException {@code validation} if there is neither a text nor a file, {@code not-found}
     */
    @Nonnull
    public CheckedTestScript check(@Nonnull String suite, @Nonnull CheckTestScript request) {
        SuiteUse use = suites.use(suite);
        Source source = source(use, request.file(), request.text());
        boolean exists = source.file() != null && files.info(use.folders().testScripts(), source.file()).isPresent();
        return checker.check(use, source.text(), source.format(), source.file(), exists, null).view();
    }

    /**
     * Validates a TestScript against the base specification of its version, with the validator that fits. Never throws for a
     * validation that could not be done: that is <em>not validated</em>, with the reason.
     */
    @Nonnull
    public ValidationView validate(@Nonnull String suite, @Nonnull ValidateTestScript request) {
        SuiteUse use = suites.use(suite);
        Source source = source(use, request.file(), request.text());
        CheckedTestScript checked = checker.check(use, source.text(), source.format(), source.file(), false, null).view();
        Optional<FhirVersion> version = TestScriptChecker.version(checked);
        if (version.isEmpty()) {
            return ValidationView.notValidated(checked.version() == null ? "unknown" : checked.version(), null, List.of(),
                    "The text is no TestScript the runner can read, so there is nothing to validate: "
                            + String.join("; ", checked.problems()));
        }
        return validators.validate(new ValidationInput(source.text(), version.get(), null, suite,
                request.validatorId()));
    }

    /**
     * Adds a TestScript to the suite: a new file, written after it passed the gates.
     *
     * @throws WorkbenchException {@code validation} for a name that is none or no TestScript name, {@code conflict} if the file
     *                            exists and {@code replace} is not set, {@code check-failed} (nothing is written) if it does
     *                            not read, does not pass the check or is invalid, {@code path-outside-workspace}
     */
    @Nonnull
    public SavedTestScript add(@Nonnull String suite, @Nonnull SaveTestScript request) {
        SuiteUse use = suites.use(suite);
        String format = sniff(request.text());
        String name = request.name() == null || request.name().isBlank() ? null : request.name().trim();
        if (name == null) {
            name = checker.check(use, request.text(), format, null, false, null).view().suggestedName();
            if (name == null) {
                throw WorkbenchException.invalid("The TestScript has no id or name to make a file name from: give one,"
                        + " TestScript-<name>.json");
            }
        }
        String problem = ArtifactNames.problem(at.hl7.testing.runner.workbench.generator.ArtifactKind.TESTSCRIPT, name);
        if (problem != null) {
            throw WorkbenchException.invalid(problem);
        }
        if (!format(name).equals(format)) {
            throw WorkbenchException.invalid("The file name ends in ." + format(name) + ", the text is " + format
                    + ": name the file TestScript-<name>." + format);
        }
        return save(use, name, request.text(), format, request.replace(), false);
    }

    /**
     * Replaces the file {@code file} with the text of the editor, after it passed the gates; the text is written as it is.
     *
     * @throws WorkbenchException {@code not-found} if there is no such file, {@code check-failed}, {@code validation}
     */
    @Nonnull
    public SavedTestScript replace(@Nonnull String suite, @Nonnull String file, @Nonnull SaveTestScript request) {
        SuiteUse use = suites.use(suite);
        existingName(file);
        if (files.info(use.folders().testScripts(), file).isEmpty()) {
            throw WorkbenchException.notFound("TestScript in the suite '" + suite + "', file", file);
        }
        String format = sniff(request.text());
        if (!format(file).equals(format)) {
            throw WorkbenchException.invalid("The file " + file + " is " + format(file) + ", the text is " + format
                    + ": a file does not change its format when it is saved");
        }
        return save(use, file, request.text(), format, true, true);
    }

    /**
     * Deletes the file; the suite's other files are not touched – a TestScript is the only thing that uses its fixtures'
     * ids, so nothing breaks, but the fixtures it used may be unused afterwards (the fixture list says so).
     */
    public void delete(@Nonnull String suite, @Nonnull String file) {
        SuiteFolders folders = suites.folders(suite);
        existingName(file);
        if (!files.delete(folders, folders.testScripts(), file)) {
            throw WorkbenchException.notFound("TestScript in the suite '" + suite + "', file", file);
        }
    }

    private SavedTestScript save(SuiteUse use, String file, String text, String format, boolean replace,
                                 boolean mustExist) {
        SuiteFolders folders = use.folders();
        files.requireWritable(folders);
        boolean exists = files.info(folders.testScripts(), file).isPresent();
        if (exists && !replace) {
            throw WorkbenchException.conflict("There is a file " + file + " in the suite '" + folders.name() + "' already;"
                    + " it is replaced only by a request that names it (replace)");
        }
        CheckedTestScript checked = checker.check(use, text, format, file, exists, null).view();
        if (!checked.passes()) {
            throw checkFailed(file, checked, null);
        }
        ValidationView validation = validators.validate(new ValidationInput(text, TestScriptChecker.version(checked)
                .orElseThrow(), null, folders.name(), null));
        if (validation.isInvalid()) {
            throw checkFailed(file, checked, validation);
        }
        files.write(folders, folders.testScripts(), file, text, replace || mustExist);
        return new SavedTestScript(file, checked, validation);
    }

    /** Nothing was written; what is wrong, in the order of the gates. */
    static WorkbenchException checkFailed(String file, CheckedTestScript checked, ValidationView validation) {
        List<String> problems = new ArrayList<>();
        if (checked.state().equals(CheckedTestScript.UNREADABLE)) {
            problems.addAll(checked.problems().stream().map(p -> "Read: " + p).toList());
        } else {
            problems.addAll(checked.problems().stream().map(p -> "Check: " + p).toList());
        }
        if (validation != null && validation.isInvalid()) {
            validation.issues().stream().filter(i -> i.severity().equals("error") || i.severity().equals("fatal"))
                    .forEach(i -> problems.add("Validate: " + i.message() + (i.expression() == null ? ""
                            : " @ " + i.expression())));
        }
        return WorkbenchException.of(WorkbenchException.Kind.CHECK_FAILED, "The TestScript " + file + " is not written: "
                + problems.size() + " problem" + (problems.size() == 1 ? "" : "s") + ". It can be kept as a draft",
                problems);
    }

    private record Source(String text, String format, String file) {
    }

    private Source source(SuiteUse use, String file, String text) {
        if (text != null) {
            String name = file == null || file.isBlank() ? null : file;
            return new Source(text, name == null ? sniff(text) : format(name), name);
        }
        if (file == null || file.isBlank()) {
            throw WorkbenchException.invalid("Give the text of a TestScript, or the name of one of the suite's files");
        }
        existingName(file);
        String read = files.read(use.folders().testScripts(), file).orElseThrow(() -> WorkbenchException.notFound(
                "TestScript in the suite '" + use.folders().name() + "', file", file));
        return new Source(read, format(file), file);
    }

    private static void existingName(String file) {
        if (!ArtifactNames.isFile(file)) {
            throw WorkbenchException.invalid("'" + file + "' is no file name of the suite: no folder, letters, digits,"
                    + " '.', '_' and '-', ending in .json or .xml");
        }
    }

    static String format(String file) {
        return file.toLowerCase(Locale.ROOT).endsWith(".xml") ? "xml" : "json";
    }

    /** JSON or XML by the first character. */
    static String sniff(String text) {
        return text.stripLeading().startsWith("<") ? "xml" : "json";
    }
}
