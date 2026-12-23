package at.hl7.testing.runner.workbench.author;

import jakarta.annotation.Nullable;

/**
 * A fixture to check: the text as it is being written, or a file of the suite.
 *
 * @param file        the file of the suite to read when there is no {@code text}; with a text, the name it is checked as
 * @param text        the text
 * @param version     the FHIR version to validate as; the suite's pin, else the newest module if absent
 * @param expectation {@code valid} or {@code invalid}, as the author means it; the mark of the file, else {@code valid}
 */
public record CheckFixture(@Nullable String file, @Nullable String text, @Nullable String version,
                           @Nullable String expectation) {
}
