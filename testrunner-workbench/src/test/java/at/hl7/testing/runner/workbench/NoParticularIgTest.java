package at.hl7.testing.runner.workbench;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The workbench ships no IG and no profile list and names none (ADR-0036, ADR-0028 principle 6): no canonical URL, package
 * id or folder of AT Core in what it ships. AT Core is test data of the runner and the lab; the tests of the services run
 * with two IGs of their own, so that a hidden dependency on one IG fails.
 */
class NoParticularIgTest {

    private static final Pattern AT_CORE = Pattern.compile("hl7\\.at|HL7AT|fhir\\.hl7\\.at|at-core|at_core|AT Core",
            Pattern.CASE_INSENSITIVE);

    @Test
    void whatTheWorkbenchShipsNamesNoParticularIg() throws IOException {
        List<String> found;
        try (Stream<Path> files = Files.walk(Path.of("src/main"))) {
            found = files.filter(Files::isRegularFile).filter(f -> AT_CORE.matcher(read(f)).find())
                    .map(Path::toString).toList();
        }

        assertThat(found).as("files that name AT Core").isEmpty();
    }

    private static String read(Path file) {
        try {
            return Files.readString(file);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
