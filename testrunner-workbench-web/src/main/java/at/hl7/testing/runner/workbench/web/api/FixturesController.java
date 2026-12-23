package at.hl7.testing.runner.workbench.web.api;

import at.hl7.testing.runner.workbench.author.CheckFixture;
import at.hl7.testing.runner.workbench.author.FixtureCheck;
import at.hl7.testing.runner.workbench.author.FixtureDetail;
import at.hl7.testing.runner.workbench.author.FixtureEntry;
import at.hl7.testing.runner.workbench.author.FixtureExpectation;
import at.hl7.testing.runner.workbench.author.Fixtures;
import at.hl7.testing.runner.workbench.author.SaveFixture;
import at.hl7.testing.runner.workbench.author.SavedFixture;
import jakarta.annotation.Nonnull;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.util.List;

/**
 * The fixtures of a suite (ADR-0030, ADR-0038): the files of its {@code Example_Instances/}, who uses each, whether each is
 * valid against the profiles it claims, and what the author means it to be.
 */
@RestController
@RequestMapping("/api/v1/suites/{suite}/fixtures")
class FixturesController {

    private final Fixtures fixtures;

    FixturesController(@Nonnull Fixtures fixtures) {
        this.fixtures = fixtures;
    }

    @GetMapping
    @Nonnull
    List<FixtureEntry> list(@PathVariable @Nonnull String suite) {
        return fixtures.list(suite);
    }

    @PostMapping
    @Nonnull
    ResponseEntity<SavedFixture> add(@PathVariable @Nonnull String suite, @RequestBody @Nonnull SaveFixture request) {
        SavedFixture saved = fixtures.add(suite, request);
        return ResponseEntity.created(URI.create("/api/v1/suites/" + suite + "/fixtures/" + saved.file())).body(saved);
    }

    @PostMapping("/check")
    @Nonnull
    FixtureCheck check(@PathVariable @Nonnull String suite, @RequestBody @Nonnull CheckFixture request) {
        return fixtures.check(suite, request);
    }

    @GetMapping("/{file}")
    @Nonnull
    FixtureDetail read(@PathVariable @Nonnull String suite, @PathVariable @Nonnull String file) {
        return fixtures.read(suite, file);
    }

    @PutMapping("/{file}")
    @Nonnull
    SavedFixture replace(@PathVariable @Nonnull String suite, @PathVariable @Nonnull String file,
                         @RequestBody @Nonnull SaveFixture request) {
        return fixtures.replace(suite, file, request);
    }

    @PutMapping("/{file}/expectation")
    @Nonnull
    FixtureEntry expect(@PathVariable @Nonnull String suite, @PathVariable @Nonnull String file,
                        @RequestBody @Nonnull FixtureExpectation expectation) {
        return fixtures.expect(suite, file, expectation);
    }

    @DeleteMapping("/{file}")
    @Nonnull
    ResponseEntity<Void> delete(@PathVariable @Nonnull String suite, @PathVariable @Nonnull String file,
                                @RequestParam(defaultValue = "false") boolean force) {
        fixtures.delete(suite, file, force);
        return ResponseEntity.noContent().build();
    }
}
