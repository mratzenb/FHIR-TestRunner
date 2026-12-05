package at.hl7.testing.runner.lab;

import at.hl7.testing.runner.core.report.ActionResult;
import at.hl7.testing.runner.core.report.Outcome;
import at.hl7.testing.runner.core.report.PhaseResult;
import at.hl7.testing.runner.core.report.RunResult;
import at.hl7.testing.runner.core.report.TestScriptResult;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The outcome of a lab run: the runner's result, a report for the console, and the way to the bytes exchanged with the
 * server.
 *
 * <p>Every request of the run is a folder {@code communication/<NN>_<TestScript>/REQ-0003_GET_Patient_123/} with
 * {@code request.http} and {@code response.http} in the run folder ({@link #exchange}); {@code report.html} in the run
 * folder links each request to it.
 */
public final class LabResult {

    private final String name;
    private final RunResult run;

    LabResult(String name, RunResult run) {
        this.name = name;
        this.run = run;
    }

    public RunResult run() {
        return run;
    }

    /** The folder of this run: reports, {@code communication/}. */
    public Path runFolder() {
        return run.runDirectory();
    }

    public TestScriptResult testScript() {
        return run.testScripts().getFirst();
    }

    public Outcome outcome() {
        return run.outcome();
    }

    /** Every executed assertion of the run, in order. */
    public List<ActionResult> assertions() {
        return actions().filter(a -> ActionResult.ASSERT.equals(a.kind())).toList();
    }

    /** The executed assertion whose description contains {@code text}. */
    public ActionResult assertion(String text) {
        return assertions().stream().filter(a -> a.description().contains(text)).findFirst()
                .orElseThrow(() -> new AssertionError("No assertion mentions '" + text + "' in " + assertions()));
    }

    private Stream<ActionResult> actions() {
        return run.testScripts().stream().flatMap(t -> t.phases().stream()).flatMap(p -> p.actions().stream());
    }

    /** The folder of the exchange of a request, e.g. {@code REQ-0002}: its {@code request.http} and {@code response.http}. */
    public Path exchange(String requestId) {
        Path communication = run.runDirectory().resolve("communication");
        try (Stream<Path> folders = Files.walk(communication, 2)) {
            Optional<Path> found = folders.filter(Files::isDirectory)
                    .filter(f -> f.getFileName().toString().startsWith(requestId + "_")).findFirst();
            return found.orElseThrow(() -> new AssertionError("No exchange " + requestId + " in " + communication));
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read " + communication, e);
        }
    }

    /** What the server answered to a request: status line, headers and body as received. */
    public String response(String requestId) {
        return Lab.read(exchange(requestId).resolve("response.http"));
    }

    /** What the runner sent: request line, headers and body as sent. */
    public String request(String requestId) {
        return Lab.read(exchange(requestId).resolve("request.http"));
    }

    /** Fails with the whole report if anything did not pass. */
    public LabResult assertPassed() {
        assertThat(outcome()).as(report()).isEqualTo(Outcome.PASS);
        return this;
    }

    /** Prints the report to the console. */
    public LabResult print() {
        System.out.println(report());
        return this;
    }

    /**
     * The report: outcome, where the results are, then every operation and assertion with its request id, and for each
     * request the folder of its exchange.
     */
    public String report() {
        StringBuilder text = new StringBuilder();
        TestScriptResult script = testScript();
        text.append("\n== lab '").append(name).append("': ").append(outcome()).append("  (")
                .append(script.fhirVersion()).append(", ").append(script.duration().toMillis()).append(" ms)\n")
                .append("   results   ").append(run.runDirectory()).append('\n')
                .append("   report    ").append(run.runDirectory().resolve("report.html")).append('\n');
        for (PhaseResult phase : script.phases()) {
            if (phase.actions().isEmpty() && phase.messages().isEmpty()) {
                continue;
            }
            text.append("   [").append(phase.kind()).append(' ').append(phase.name()).append("] ").append(phase.outcome())
                    .append('\n');
            for (ActionResult action : phase.actions()) {
                text.append("     ").append(symbol(action)).append(' ').append(action.kind()).append("  ")
                        .append(action.description());
                if (action.requestId() != null) {
                    text.append("   ").append(action.requestId());
                }
                text.append('\n');
                if (action.message() != null) {
                    text.append("          ").append(action.message().replace("\n", "\n          ")).append('\n');
                }
            }
            for (String message : phase.messages()) {
                if (phase.actions().stream().noneMatch(a -> message.equals(a.message()))) {
                    text.append("     ! ").append(message).append('\n');
                }
            }
        }
        List<Exchange> exchanges = exchanges();
        if (!exchanges.isEmpty()) {
            text.append("   exchanges (request.http and response.http in each folder)\n");
            for (Exchange exchange : exchanges) {
                text.append("     ").append(exchange.id()).append("  ").append(exchange.request()).append("  ->  ")
                        .append(exchange.response()).append('\n').append("       ").append(exchange.folder()).append('\n');
            }
        }
        return text.toString();
    }

    /** One request and what came back, as written to the communication log. */
    public record Exchange(String id, String request, String response, Path folder) {
    }

    /** Every exchange of the run in the order of the request ids, including those of fixtures and clean-up. */
    public List<Exchange> exchanges() {
        Path communication = run.runDirectory().resolve("communication");
        if (!Files.isDirectory(communication)) {
            return List.of();
        }
        try (Stream<Path> folders = Files.walk(communication, 2)) {
            return folders.filter(Files::isDirectory).filter(f -> f.getFileName().toString().startsWith("REQ-"))
                    .sorted().map(LabResult::exchangeOf).toList();
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read " + communication, e);
        }
    }

    private static Exchange exchangeOf(Path folder) {
        String name = folder.getFileName().toString();
        String request = firstLine(folder.resolve("request.http")).replaceFirst(" HTTP/[0-9.]+$", "");
        Path response = folder.resolve("response.http");
        String answer = Files.exists(response) ? firstLine(response) : "no response (error.txt)";
        return new Exchange(name.substring(0, name.indexOf('_')), request, answer, folder);
    }

    private static String firstLine(Path file) {
        String text = Lab.read(file);
        int end = text.indexOf('\n');
        return end < 0 ? text : text.substring(0, end);
    }

    private static String symbol(ActionResult action) {
        return switch (action.outcome()) {
            case PASS -> action.warning() ? "~" : "+";
            case FAIL -> "FAIL";
            case ERROR -> "ERROR";
            case SKIP -> "-";
        };
    }
}
