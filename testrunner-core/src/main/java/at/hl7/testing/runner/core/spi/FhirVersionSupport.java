package at.hl7.testing.runner.core.spi;

import at.hl7.testing.runner.core.model.Body;
import at.hl7.testing.runner.core.model.FhirVersion;
import at.hl7.testing.runner.core.model.TestScript;
import jakarta.annotation.Nonnull;

/**
 * Support for one FHIR version: reading TestScripts of that version into the version-neutral model, writing a
 * TestScript from it, and evaluating FHIRPath on resources of that version.
 *
 * <p>Implementations are found with {@link java.util.ServiceLoader}; a module registers its implementation in
 * {@code META-INF/services/at.hl7.testing.runner.core.spi.FhirVersionSupport}. Supporting a new FHIR version (R6)
 * means adding such a module, the core stays untouched. Implementations must be thread-safe.
 */
public interface FhirVersionSupport {

    /** The FHIR version supported. */
    @Nonnull
    FhirVersion version();

    /** Checks whether {@code content} is a TestScript of this version. Used to detect the version of a TestScript. */
    @Nonnull
    ReadCheck check(@Nonnull Body content);

    /**
     * Reads a TestScript of this version.
     *
     * @throws TestScriptFormatException if the content is no TestScript or violates the rules of this version
     */
    @Nonnull
    TestScriptRead readTestScript(@Nonnull Body content);

    /** FHIRPath evaluation for resources of this version. */
    @Nonnull
    FhirPathEvaluator fhirPath();

    /**
     * Writes a {@code TestScript} resource of this version from a modelled TestScript, as a new TestScript is
     * generated. For everything {@link #readTestScript} reads, {@code readTestScript(writeTestScript(t, info))} gives
     * {@code t} again, if {@code t} has the {@code url} and {@code name} that {@code info} would otherwise supply.
     *
     * <p>This is for <em>generation</em>. The model holds what the runner executes, not the whole resource, so
     * reading a file into the model and writing it back would delete what the runner ignores: a TestScript that is
     * edited is edited as text. The {@link TestScript#fhirVersion()} of the model is not checked: writing it with
     * the module of another version re-targets it.
     *
     * @param info what a valid TestScript needs besides the model
     * @return the {@code TestScript} as JSON
     * @throws TestScriptFormatException     if this version cannot express something of the TestScript (a check or code
     *                                       it lacks, a contained fixture, an assertion in the teardown), or the resource
     *                                       would lack an element it needs; the message names the element
     * @throws UnsupportedOperationException if the module cannot write TestScripts
     */
    @Nonnull
    default Body writeTestScript(@Nonnull TestScript testScript, @Nonnull AuthoringInfo info) {
        throw new UnsupportedOperationException("The FHIR " + version() + " module cannot write TestScripts");
    }

    /**
     * Writes a {@code TestReport} resource of this version.
     *
     * @return the {@code TestReport} as JSON
     * @throws UnsupportedOperationException if the module cannot write TestReports
     */
    @Nonnull
    default Body testReport(@Nonnull TestReportContent content) {
        throw new UnsupportedOperationException("The FHIR " + version() + " module cannot write TestReports");
    }
}
