package at.hl7.testing.runner.workbench.web.api;

import at.hl7.testing.runner.workbench.generate.GeneratorView;
import at.hl7.testing.runner.workbench.generate.Generators;
import jakarta.annotation.Nonnull;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * The generators of the workbench and of the adapters on the class path (ADR-0030, ADR-0037): what they accept, their options –
 * so that a form can be drawn for one the front end has never seen – and whether they can be used.
 */
@RestController
@RequestMapping("/api/v1/generators")
class GeneratorsController {

    private final Generators generators;

    GeneratorsController(@Nonnull Generators generators) {
        this.generators = generators;
    }

    @GetMapping
    @Nonnull
    List<GeneratorView> list() {
        return generators.list();
    }
}
