package at.hl7.testing.runner.core.evaluate;

/** The languages an expression of an assertion or a variable can be written in. */
public enum EvaluationKind {

    /** FHIRPath, {@code assert.expression} and {@code variable.expression}: on JSON and XML alike, by the FHIR version's engine. */
    FHIRPATH,

    /** JSONPath, {@code assert.path} and {@code variable.path} on a JSON body. */
    JSONPATH,

    /** XPath, {@code assert.path} and {@code variable.path} on an XML body, evaluated without namespaces. */
    XPATH
}
