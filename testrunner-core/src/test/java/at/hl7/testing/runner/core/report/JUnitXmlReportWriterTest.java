package at.hl7.testing.runner.core.report;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.w3c.dom.Document;
import org.w3c.dom.Element;

import javax.xml.parsers.DocumentBuilderFactory;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import static at.hl7.testing.runner.core.report.HtmlReportWriterTest.phase;
import static at.hl7.testing.runner.core.report.HtmlReportWriterTest.script;
import static org.assertj.core.api.Assertions.assertThat;

class JUnitXmlReportWriterTest {

    /**
     * Characters no XML 1.0 document may contain, not even escaped: a control character, half a surrogate pair (as cutting
     * a text leaves it) and a non-character. Then what it may: a tab, an umlaut and a character of two chars.
     */
    private static final String ODD = "a\u0001b\ud83dc\uffffd\t\u00fc\ud83d\ude00";
    private static final String READABLE = "a\ufffdb\ufffdc\ufffdd\t\u00fc\ud83d\ude00";
    /** A parser reads a tab in an attribute as a blank. */
    private static final String IN_ATTRIBUTE = READABLE.replace('\t', ' ');

    @TempDir
    Path dir;

    @Test
    void aReportWithCharactersXmlDoesNotAllowCanStillBeRead() throws Exception {
        Document report = write(script(1, ODD,
                phase(PhaseKind.SETUP, "Setup", Outcome.PASS, List.of(), PhaseMessage.warning(ODD)),
                phase(PhaseKind.TEST, ODD, Outcome.FAIL, List.of(), PhaseMessage.of("first " + ODD),
                        PhaseMessage.of("second " + ODD)),
                phase(PhaseKind.TEARDOWN, "Teardown", Outcome.ERROR, List.of(), PhaseMessage.of(ODD))));

        assertThat(element(report, "testsuite").getAttribute("name")).isEqualTo(IN_ATTRIBUTE);
        assertThat(element(report, "system-out").getTextContent()).isEqualTo("WARNING: " + READABLE);
        assertThat(element(report, "failure").getAttribute("message")).isEqualTo("first " + IN_ATTRIBUTE);
        assertThat(element(report, "failure").getTextContent()).isEqualTo("second " + READABLE);
        assertThat(element(report, "error").getAttribute("message")).isEqualTo(IN_ATTRIBUTE);
    }

    private Document write(TestScriptResult testScript) throws Exception {
        Path file = new JUnitXmlReportWriter().write(new RunResult("run", dir, Instant.EPOCH, Duration.ofSeconds(1),
                List.of(testScript), Map.of()), dir);
        return DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file.toFile());
    }

    private static Element element(Document report, String name) {
        return (Element) report.getElementsByTagName(name).item(0);
    }
}
