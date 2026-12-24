package at.hl7.testing.runner.workbench.author;

import jakarta.annotation.Nonnull;
import jakarta.annotation.Nullable;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * What an operation and an assertion can hold in a FHIR version, for a form to be drawn from (ADR-0034, ADR-0028 P4): the elements
 * with their types, the kinds of check with the operators each allows, the types of operation with what each needs. The rules are the
 * runner's own ({@code ActionVocabulary} of the core); this is that, arranged for a form.
 *
 * @param version    the FHIR version
 * @param operation  the elements of an operation the form edits, in the order of the specification
 * @param assertion  the elements of an assertion the form edits that are not a check, in the order of the specification
 * @param checks     the kinds of check: an assertion has exactly one
 * @param operations the types of operation
 * @param operators  every operator the runner evaluates
 * @param newOperation what a new operation starts with, by element
 * @param newAssertion what a new assertion starts with, by element
 */
public record StructureSchema(@Nonnull String version, @Nonnull List<FieldSpec> operation, @Nonnull List<FieldSpec> assertion,
                              @Nonnull List<CheckSpec> checks, @Nonnull List<OperationSpec> operations,
                              @Nonnull List<String> operators, @Nonnull Map<String, String> newOperation,
                              @Nonnull Map<String, String> newAssertion) {

    public StructureSchema {
        operation = List.copyOf(operation);
        assertion = List.copyOf(assertion);
        checks = List.copyOf(checks);
        operations = List.copyOf(operations);
        operators = List.copyOf(operators);
        newOperation = Collections.unmodifiableMap(new LinkedHashMap<>(newOperation));
        newAssertion = Collections.unmodifiableMap(new LinkedHashMap<>(newAssertion));
    }

    /**
     * An element.
     *
     * @param name        the element
     * @param label       a short name for the form
     * @param description what it is
     * @param type        {@code string}, {@code code}, {@code boolean}, {@code integer} or {@code coding} (the operation type: its
     *                    {@code code} is the value)
     * @param choices     the values a {@code code} offers; empty for free text
     * @param refers      what an id names: {@code ids} (a fixture or a kept response), {@code profiles}, or {@code none}
     * @param advanced    whether a form keeps it out of the way
     */
    public record FieldSpec(@Nonnull String name, @Nonnull String label, @Nonnull String description, @Nonnull String type,
                            @Nonnull List<String> choices, @Nonnull String refers, boolean advanced) {

        public FieldSpec {
            choices = List.copyOf(choices);
        }
    }

    /**
     * A kind of check: the element of {@code assert} that says what is checked.
     *
     * @param name              the element
     * @param label             a short name for the form
     * @param description       what it checks
     * @param type              the type of its value, as {@link FieldSpec#type()}
     * @param choices           the values a {@code code} offers
     * @param refers            what an id names
     * @param example           a value that makes sense, for a check that has just been chosen
     * @param operators         the operators it can be used with, the default first; empty if it ignores the operator or the runner cannot
     *                          evaluate it
     * @param comparesWithValue whether the assertion needs {@code value} or {@code compareToSourceId}
     * @param supported         whether the runner can evaluate it
     * @param unsupportedReason why not
     */
    public record CheckSpec(@Nonnull String name, @Nonnull String label, @Nonnull String description, @Nonnull String type,
                            @Nonnull List<String> choices, @Nonnull String refers, @Nonnull String example,
                            @Nonnull List<String> operators,
                            boolean comparesWithValue, boolean supported, @Nullable String unsupportedReason) {

        public CheckSpec {
            choices = List.copyOf(choices);
            operators = List.copyOf(operators);
        }
    }

    /**
     * A type of operation.
     *
     * @param code           the code written in a TestScript
     * @param label          a short name for the form
     * @param defaultMethod  the HTTP method, none if the type names none
     * @param needsSource    whether it sends a body and so needs a {@code sourceId}
     * @param needsResource  whether {@code params} need a resource type
     * @param fixedUrl       whether the address is fixed, {@code [base]} or {@code [base]/metadata}
     * @param allowsTargetId whether it may name a {@code targetId}
     * @param allowsParams   whether it may have {@code params}
     */
    public record OperationSpec(@Nonnull String code, @Nonnull String label, @Nullable String defaultMethod, boolean needsSource,
                                boolean needsResource, boolean fixedUrl, boolean allowsTargetId, boolean allowsParams) {
    }
}
