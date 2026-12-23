package at.hl7.testing.runner.workbench.web.api;

import at.hl7.testing.runner.workbench.ig.IgCheck;
import at.hl7.testing.runner.workbench.ig.IgEntries;
import at.hl7.testing.runner.workbench.ig.IgProfileView;
import at.hl7.testing.runner.workbench.workspace.IgEntry;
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
 * IG entries (ADR-0030, ADR-0036): list, create, change, delete; {@code check} resolves one as a run would, and
 * {@code profiles} lists the profiles it defines.
 */
@RestController
@RequestMapping("/api/v1/igs")
class IgsController {

    private final IgEntries igs;

    IgsController(@Nonnull IgEntries igs) {
        this.igs = igs;
    }

    @GetMapping
    @Nonnull
    List<IgEntry> list() {
        return igs.list();
    }

    @PostMapping
    @Nonnull
    ResponseEntity<IgEntry> create(@RequestBody @Nonnull IgEntry entry) {
        IgEntry created = igs.create(entry);
        return ResponseEntity.created(URI.create("/api/v1/igs/" + created.id())).body(created);
    }

    @GetMapping("/{id}")
    @Nonnull
    IgEntry get(@PathVariable @Nonnull String id) {
        return igs.get(id);
    }

    @PutMapping("/{id}")
    @Nonnull
    IgEntry update(@PathVariable @Nonnull String id, @RequestBody @Nonnull IgEntry entry) {
        return igs.update(id, entry);
    }

    @DeleteMapping("/{id}")
    @Nonnull
    ResponseEntity<Void> delete(@PathVariable @Nonnull String id) {
        igs.delete(id);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/{id}/check")
    @Nonnull
    IgCheck check(@PathVariable @Nonnull String id) {
        return igs.check(id);
    }

    @GetMapping("/{id}/profiles")
    @Nonnull
    List<IgProfileView> profiles(@PathVariable @Nonnull String id) {
        return igs.profiles(id);
    }
}
