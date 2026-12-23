package at.hl7.testing.runner.workbench.web.api;

import at.hl7.testing.runner.workbench.generate.DraftSummary;
import at.hl7.testing.runner.workbench.generate.DraftView;
import at.hl7.testing.runner.workbench.generate.Drafts;
import at.hl7.testing.runner.workbench.generate.NewDraft;
import at.hl7.testing.runner.workbench.generate.SaveDraft;
import at.hl7.testing.runner.workbench.generate.SavedDraft;
import at.hl7.testing.runner.workbench.generate.UpdateArtifact;
import jakarta.annotation.Nonnull;
import jakarta.annotation.Nullable;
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
 * Drafts (ADR-0030, ADR-0034, ADR-0037): what a generation returned, and text the author kept because it did not pass the
 * gates. {@code POST …/save} writes the whole result into the suite, after the author has seen the files and the state of each.
 */
@RestController
@RequestMapping("/api/v1/drafts")
class DraftsController {

    private final Drafts drafts;

    DraftsController(@Nonnull Drafts drafts) {
        this.drafts = drafts;
    }

    @GetMapping
    @Nonnull
    List<DraftSummary> list(@RequestParam(required = false) @Nullable String suite) {
        return drafts.list(suite);
    }

    @PostMapping
    @Nonnull
    ResponseEntity<DraftView> keep(@RequestBody @Nonnull NewDraft request) {
        DraftView draft = drafts.create(request);
        return ResponseEntity.created(URI.create("/api/v1/drafts/" + draft.id())).body(draft);
    }

    @GetMapping("/{id}")
    @Nonnull
    DraftView get(@PathVariable @Nonnull String id, @RequestParam(defaultValue = "false") boolean validate) {
        return drafts.get(id, validate);
    }

    @DeleteMapping("/{id}")
    @Nonnull
    ResponseEntity<Void> delete(@PathVariable @Nonnull String id) {
        drafts.delete(id);
        return ResponseEntity.noContent().build();
    }

    @PutMapping("/{id}/artifacts/{artifactId}")
    @Nonnull
    DraftView update(@PathVariable @Nonnull String id, @PathVariable @Nonnull String artifactId,
                     @RequestBody @Nonnull UpdateArtifact change) {
        return drafts.update(id, artifactId, change);
    }

    @PostMapping("/{id}/save")
    @Nonnull
    SavedDraft save(@PathVariable @Nonnull String id, @RequestBody @Nonnull SaveDraft request) {
        return drafts.save(id, request);
    }
}
