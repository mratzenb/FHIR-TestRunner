package at.hl7.testing.runner.validation.cli;

import at.hl7.testing.runner.core.spi.ValidationResult;
import at.hl7.testing.runner.core.spi.ValidatorUnavailableException;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Reads the OperationOutcome written by the validator. The issue elements used are the same in R4 and R5. With
 * several input files the validator writes a Bundle of OperationOutcomes; all their issues are collected.
 *
 * <p>Never a silent pass: the validator reports every validation with at least one issue – "All OK" if it found nothing –
 * and every issue with a severity. An answer without them does not show that anything was validated, so it is no valid
 * result but a {@link ValidatorUnavailableException}.
 */
final class OperationOutcomeReader {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String LINE = "http://hl7.org/fhir/StructureDefinition/operationoutcome-issue-line";
    private static final String COLUMN = "http://hl7.org/fhir/StructureDefinition/operationoutcome-issue-col";

    private OperationOutcomeReader() {
    }

    static ValidationResult read(String json) {
        JsonNode root;
        try {
            root = JSON.readTree(json);
        } catch (JsonProcessingException e) {
            throw new ValidatorUnavailableException("The FHIR validator wrote an unreadable result: " + e.getOriginalMessage(), e);
        }
        List<ValidationResult.Issue> issues = new ArrayList<>();
        switch (root.path("resourceType").asText()) {
            case "Bundle" -> {
                if (root.path("entry").isEmpty()) {
                    throw noIssues("a Bundle without entries");
                }
                root.path("entry").forEach(entry -> collect(entry.path("resource"), issues));
            }
            default -> collect(root, issues);
        }
        return new ValidationResult(issues);
    }

    private static ValidatorUnavailableException noIssues(String answer) {
        return new ValidatorUnavailableException("The FHIR validator wrote " + answer + ": no issues, not even \"All OK\", so"
                + " nothing shows that it validated the resource");
    }

    private static void collect(JsonNode outcome, List<ValidationResult.Issue> issues) {
        if (!outcome.path("resourceType").asText().equals("OperationOutcome")) {
            throw new ValidatorUnavailableException("The FHIR validator wrote no OperationOutcome but a "
                    + outcome.path("resourceType").asText("document without resourceType"));
        }
        if (outcome.path("issue").isEmpty()) {
            throw noIssues("an empty OperationOutcome");
        }
        for (JsonNode issue : outcome.path("issue")) {
            String text = issue.path("details").path("text").asText(issue.path("diagnostics").asText(""));
            if (isAllOk(issue, text)) {
                continue;
            }
            String location = issue.path("expression").path(0).asText(issue.path("location").path(0).asText(null));
            issues.add(new ValidationResult.Issue(severity(issue.path("severity").asText(), text), location, text,
                    position(issue, LINE), position(issue, COLUMN)));
        }
    }

    /** The line or column the validator put into an extension of the issue, if it did. */
    private static Integer position(JsonNode issue, String url) {
        for (JsonNode extension : issue.path("extension")) {
            if (url.equals(extension.path("url").asText()) && extension.path("valueInteger").canConvertToInt()) {
                int value = extension.path("valueInteger").asInt();
                return value > 0 ? value : null;
            }
        }
        return null;
    }

    /** The validator reports a clean result as a single information issue "All OK". */
    private static boolean isAllOk(JsonNode issue, String text) {
        return "information".equals(issue.path("severity").asText()) && "All OK".equalsIgnoreCase(text.trim());
    }

    private static ValidationResult.Severity severity(String code, String text) {
        return switch (code.toLowerCase(Locale.ROOT)) {
            case "fatal" -> ValidationResult.Severity.FATAL;
            case "error" -> ValidationResult.Severity.ERROR;
            case "warning" -> ValidationResult.Severity.WARNING;
            case "information", "success" -> ValidationResult.Severity.INFORMATION; // success: since FHIR R5
            default -> throw new ValidatorUnavailableException("The FHIR validator wrote an issue without a known severity"
                    + (code.isEmpty() ? "" : " ('" + code + "')") + ", which could be an error: " + text);
        };
    }
}
