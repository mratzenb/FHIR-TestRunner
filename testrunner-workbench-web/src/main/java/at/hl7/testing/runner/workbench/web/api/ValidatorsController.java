package at.hl7.testing.runner.workbench.web.api;

import at.hl7.testing.runner.workbench.validate.ValidatorCheck;
import at.hl7.testing.runner.workbench.validate.ValidatorView;
import at.hl7.testing.runner.workbench.validate.Validators;
import at.hl7.testing.runner.workbench.workspace.ValidatorProfile;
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
 * The validators the workbench can use (ADR-0035): the managed one of its settings, and the attached ones of the workspace; and
 * the check that proves a validator validates.
 */
@RestController
@RequestMapping("/api/v1/validators")
class ValidatorsController {

    private final Validators validators;

    ValidatorsController(@Nonnull Validators validators) {
        this.validators = validators;
    }

    @GetMapping
    @Nonnull
    List<ValidatorView> list() {
        return validators.list();
    }

    @PostMapping
    @Nonnull
    ResponseEntity<ValidatorView> create(@RequestBody @Nonnull ValidatorProfile profile) {
        ValidatorView created = validators.create(profile);
        return ResponseEntity.created(URI.create("/api/v1/validators/" + created.id())).body(created);
    }

    @PutMapping("/{id}")
    @Nonnull
    ValidatorView update(@PathVariable @Nonnull String id, @RequestBody @Nonnull ValidatorProfile profile) {
        return validators.update(id, profile);
    }

    @DeleteMapping("/{id}")
    @Nonnull
    ResponseEntity<Void> delete(@PathVariable @Nonnull String id) {
        validators.delete(id);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/{id}/check")
    @Nonnull
    ValidatorCheck check(@PathVariable @Nonnull String id) {
        return validators.check(id);
    }
}
