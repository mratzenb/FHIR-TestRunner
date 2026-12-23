package at.hl7.testing.runner.workbench.web.api;

import at.hl7.testing.runner.workbench.author.CheckTestScript;
import at.hl7.testing.runner.workbench.author.CheckedTestScript;
import at.hl7.testing.runner.workbench.author.SaveTestScript;
import at.hl7.testing.runner.workbench.author.SavedTestScript;
import at.hl7.testing.runner.workbench.author.TestScriptEntry;
import at.hl7.testing.runner.workbench.author.TestScriptFile;
import at.hl7.testing.runner.workbench.author.TestScripts;
import at.hl7.testing.runner.workbench.author.ValidateTestScript;
import at.hl7.testing.runner.workbench.validate.ValidationView;
import jakarta.annotation.Nonnull;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.util.List;

/**
 * The TestScripts of a suite (ADR-0030, ADR-0034): list, read, check, validate, add, edit and delete. A TestScript is a file in
 * the suite's {@code Test_Scripts/}; everything that enters the suite passes the same gates, and a text is written as it is.
 */
@RestController
@RequestMapping("/api/v1/suites/{suite}/testscripts")
class TestScriptsController {

    private final TestScripts testScripts;

    TestScriptsController(@Nonnull TestScripts testScripts) {
        this.testScripts = testScripts;
    }

    @GetMapping
    @Nonnull
    List<TestScriptEntry> list(@PathVariable @Nonnull String suite) {
        return testScripts.list(suite);
    }

    @PostMapping
    @Nonnull
    ResponseEntity<SavedTestScript> add(@PathVariable @Nonnull String suite, @RequestBody @Nonnull SaveTestScript request) {
        SavedTestScript saved = testScripts.add(suite, request);
        return ResponseEntity.created(URI.create("/api/v1/suites/" + suite + "/testscripts/" + saved.file())).body(saved);
    }

    @PostMapping("/check")
    @Nonnull
    CheckedTestScript check(@PathVariable @Nonnull String suite, @RequestBody @Nonnull CheckTestScript request) {
        return testScripts.check(suite, request);
    }

    @PostMapping("/validate")
    @Nonnull
    ValidationView validate(@PathVariable @Nonnull String suite, @RequestBody @Nonnull ValidateTestScript request) {
        return testScripts.validate(suite, request);
    }

    @GetMapping("/{file}")
    @Nonnull
    TestScriptFile read(@PathVariable @Nonnull String suite, @PathVariable @Nonnull String file) {
        return testScripts.read(suite, file);
    }

    @PutMapping("/{file}")
    @Nonnull
    SavedTestScript replace(@PathVariable @Nonnull String suite, @PathVariable @Nonnull String file,
                            @RequestBody @Nonnull SaveTestScript request) {
        return testScripts.replace(suite, file, request);
    }

    @DeleteMapping("/{file}")
    @Nonnull
    ResponseEntity<Void> delete(@PathVariable @Nonnull String suite, @PathVariable @Nonnull String file) {
        testScripts.delete(suite, file);
        return ResponseEntity.noContent().build();
    }
}
