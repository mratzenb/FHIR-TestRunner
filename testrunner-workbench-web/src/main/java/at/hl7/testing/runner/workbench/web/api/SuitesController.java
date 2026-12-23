package at.hl7.testing.runner.workbench.web.api;

import at.hl7.testing.runner.workbench.suite.SuiteIgs;
import at.hl7.testing.runner.workbench.suite.SuiteView;
import at.hl7.testing.runner.workbench.suite.Suites;
import at.hl7.testing.runner.workbench.workspace.Suite;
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
 * Suites and the IGs bound to them (ADR-0030, ADR-0036). Reading and writing the TestScripts of a suite is authoring, a
 * later phase.
 */
@RestController
@RequestMapping("/api/v1/suites")
class SuitesController {

    private final Suites suites;

    SuitesController(@Nonnull Suites suites) {
        this.suites = suites;
    }

    /** @param igs the ids of the IG entries the suite uses, in this order */
    record IgIds(@Nonnull List<String> igs) {
    }

    @GetMapping
    @Nonnull
    List<SuiteView> list() {
        return suites.list();
    }

    @PostMapping
    @Nonnull
    ResponseEntity<SuiteView> create(@RequestBody @Nonnull Suite suite) {
        SuiteView created = suites.create(suite);
        return ResponseEntity.created(URI.create("/api/v1/suites/" + created.name())).body(created);
    }

    @GetMapping("/{name}")
    @Nonnull
    SuiteView get(@PathVariable @Nonnull String name) {
        return suites.get(name);
    }

    @PutMapping("/{name}")
    @Nonnull
    SuiteView update(@PathVariable @Nonnull String name, @RequestBody @Nonnull Suite suite) {
        return suites.update(name, suite);
    }

    @DeleteMapping("/{name}")
    @Nonnull
    ResponseEntity<Void> delete(@PathVariable @Nonnull String name) {
        suites.delete(name);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/{name}/igs")
    @Nonnull
    SuiteIgs igs(@PathVariable @Nonnull String name) {
        return suites.igs(name);
    }

    @PutMapping("/{name}/igs")
    @Nonnull
    SuiteIgs setIgs(@PathVariable @Nonnull String name, @RequestBody @Nonnull IgIds body) {
        return suites.setIgs(name, body.igs());
    }
}
