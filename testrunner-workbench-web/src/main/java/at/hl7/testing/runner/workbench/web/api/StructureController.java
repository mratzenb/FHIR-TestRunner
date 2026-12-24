package at.hl7.testing.runner.workbench.web.api;

import at.hl7.testing.runner.workbench.author.Structure;
import at.hl7.testing.runner.workbench.author.StructureRequest;
import at.hl7.testing.runner.workbench.author.StructureSchema;
import at.hl7.testing.runner.workbench.author.TestScriptStructure;
import jakarta.annotation.Nonnull;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The structured editor of a TestScript (ADR-0034, ADR-0028 P4): what an operation and an assertion can hold, and a TestScript described
 * by its parts, with edits by the path of an element. The controller maps; the rules are the service's and the runner's.
 */
@RestController
@RequestMapping("/api/v1")
class StructureController {

    private final TestScriptStructure structure;

    StructureController(@Nonnull TestScriptStructure structure) {
        this.structure = structure;
    }

    @GetMapping("/testscript-schemas/{version}")
    @Nonnull
    StructureSchema schema(@PathVariable @Nonnull String version) {
        return structure.schema(version);
    }

    @PostMapping("/suites/{suite}/testscripts/structure")
    @Nonnull
    Structure describe(@PathVariable @Nonnull String suite, @RequestBody @Nonnull StructureRequest request) {
        return structure.describe(suite, request);
    }
}
