package at.hl7.testing.runner.workbench.web.api;

import at.hl7.testing.runner.workbench.Workbench;
import jakarta.annotation.Nonnull;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** What the front end needs to know about the workbench it talks to. */
@RestController
@RequestMapping("/api/v1/workbench")
class WorkbenchController {

    private final Workbench workbench;

    WorkbenchController(@Nonnull Workbench workbench) {
        this.workbench = workbench;
    }

    /**
     * @param apiVersion    the version of the API, {@code v1}
     * @param workspace     the workspace folder
     * @param fhirVersions  the FHIR versions there is a module for, oldest first
     * @param redactHeaders the headers whose values are masked and that a server profile may only set by reference
     */
    record Info(@Nonnull String apiVersion, @Nonnull String workspace, @Nonnull List<String> fhirVersions,
                @Nonnull List<String> redactHeaders) {
    }

    @GetMapping
    @Nonnull
    Info info() {
        return new Info("v1", workbench.workspace().root().toString(),
                workbench.fhirVersions().stream().map(Enum::name).toList(), workbench.redactHeaders());
    }
}
