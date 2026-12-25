package at.hl7.testing.runner.core.report;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** Finding the exchanges a run wrote to its communication log, by request id. */
class RunExchangesTest {

    @TempDir
    Path run;

    private Path exchange(String testScript, String folder, String... files) throws Exception {
        Path dir = Files.createDirectories(run.resolve("communication").resolve(testScript).resolve(folder));
        for (int i = 0; i < files.length; i += 2) {
            Files.writeString(dir.resolve(files[i]), files[i + 1]);
        }
        return dir;
    }

    @Test
    void findsAnExchangeByItsRequestIdAcrossTestScripts() throws Exception {
        exchange("01_a", "REQ-0001_GET_metadata", "request.http", "GET /metadata", "response.http", "HTTP/1.1 200 OK");
        exchange("02_b", "REQ-0002_POST_Patient", "request.http", "POST /Patient", "error.txt", "connection refused");
        Files.createDirectories(run.resolve("communication/01_a/not-an-exchange"));

        RunExchanges exchanges = RunExchanges.of(run);

        assertThat(exchanges.folders()).containsExactly(
                Map.entry("REQ-0001", "communication/01_a/REQ-0001_GET_metadata"),
                Map.entry("REQ-0002", "communication/02_b/REQ-0002_POST_Patient"));
        RunExchanges.Exchange first = exchanges.find("REQ-0001").orElseThrow();
        assertThat(first.request()).isEqualTo("GET /metadata");
        assertThat(first.response()).isEqualTo("HTTP/1.1 200 OK");
        assertThat(first.error()).as("a response came").isEmpty();
        assertThat(first.folder()).isEqualTo("communication/01_a/REQ-0001_GET_metadata");
        RunExchanges.Exchange second = exchanges.find("REQ-0002").orElseThrow();
        assertThat(second.responseFile()).as("no response came").isNull();
        assertThat(second.response()).isEmpty();
        assertThat(second.error()).isEqualTo("connection refused");
    }

    @Test
    void listsTheBodiesThatAreNoText() throws Exception {
        Path dir = exchange("01_a", "REQ-0001_GET_Binary_doc", "request.http", "GET /Binary/doc", "response.http",
                "HTTP/1.1 200 OK\n\n[3 bytes, not text: response.body.pdf]");
        Files.write(dir.resolve("response.body.pdf"), new byte[]{1, 2, 3});

        RunExchanges.Exchange exchange = RunExchanges.of(run).find("REQ-0001").orElseThrow();

        assertThat(exchange.bodyFiles()).extracting(p -> p.getFileName().toString()).containsExactly("response.body.pdf");
    }

    @Test
    void anUnknownOrMalformedRequestIdFindsNothing() throws Exception {
        exchange("01_a", "REQ-0001_GET_metadata", "request.http", "GET /metadata");

        RunExchanges exchanges = RunExchanges.of(run);

        assertThat(exchanges.find("REQ-0009")).isEmpty();
        assertThat(exchanges.find("../../etc")).isEmpty();
        assertThat(exchanges.find("REQ-0001_GET_metadata")).isEmpty();
    }

    @Test
    void aRunWithoutACommunicationLogHasNoExchanges() {
        RunExchanges exchanges = RunExchanges.of(run);

        assertThat(exchanges.isEmpty()).isTrue();
        assertThat(exchanges.folders()).isEmpty();
        assertThat(RunExchanges.of(run.resolve("no-such-run")).isEmpty()).isTrue();
    }
}
