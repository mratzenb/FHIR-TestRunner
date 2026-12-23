package at.hl7.testing.runner.workbench.author;

import at.hl7.testing.runner.workbench.validate.ValidationView;
import jakarta.annotation.Nonnull;
import jakarta.annotation.Nullable;

import java.util.List;

/**
 * What the workbench says about a fixture: whether it is a resource, and – against the profiles it claims, with the IGs of the
 * suite – whether it is valid, read together with what the author means it to be (ADR-0038). A fixture meant to be invalid is
 * not flagged for being invalid; one meant to be valid is, and is then not written.
 *
 * @param resourceType the {@code resourceType}, {@code null} if it is no FHIR resource
 * @param resourceId   its {@code id}
 * @param claims       the profiles it claims
 * @param version      the FHIR version it was validated as
 * @param expectation  {@code valid} or {@code invalid}
 * @param reason       why it is meant to be invalid
 * @param state        {@code valid}, {@code invalid} or {@code not-validated}: of all its validations together – a resource that
 *                     is invalid against any profile it claims is invalid, one that is not valid against all of them and not
 *                     invalid against any is not validated
 * @param validations  one validation per claimed profile, or one against the base specification if it claims none
 * @param findings     what to act on: it is invalid and should not be; it is valid and was meant not to be
 * @param problems     what is wrong with the file itself – it is no JSON or XML –; nothing is validated then, and it is not
 *                     written
 * @param notes        what to know without acting on it: no resource type (it cannot be validated), a file name that does not
 *                     match the resource type (a reference to the type does not find it)
 * @param savable      whether it may be written to the suite: it parses and is not invalid unless meant to be
 * @param exists       whether a file of that name is in the suite already
 */
public record FixtureCheck(@Nullable String resourceType, @Nullable String resourceId, @Nonnull List<String> claims,
                           @Nonnull String version, @Nonnull String expectation, @Nullable String reason,
                           @Nonnull String state, @Nonnull List<ValidationView> validations,
                           @Nonnull List<String> findings, @Nonnull List<String> problems, @Nonnull List<String> notes,
                           boolean savable, boolean exists) {

    public FixtureCheck {
        claims = List.copyOf(claims);
        validations = List.copyOf(validations);
        findings = List.copyOf(findings);
        problems = List.copyOf(problems);
        notes = List.copyOf(notes);
    }
}
