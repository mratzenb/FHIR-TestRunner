package at.hl7.testing.runner.workbench.run;

import at.hl7.testing.runner.core.model.FhirVersion;
import at.hl7.testing.runner.core.report.ActionResult;
import at.hl7.testing.runner.core.report.Outcome;
import at.hl7.testing.runner.core.report.PhaseKind;
import at.hl7.testing.runner.core.report.PhaseMessage;
import at.hl7.testing.runner.core.report.PhaseResult;
import at.hl7.testing.runner.core.report.RunExchanges;
import at.hl7.testing.runner.core.report.RunResult;
import at.hl7.testing.runner.core.report.TestScriptResult;
import at.hl7.testing.runner.workbench.common.WorkbenchException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.Nullable;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * The runs of the workspace, as the folders the runner wrote (ADR-0030: "history is a listing of that folder, so a run made by the CLI
 * shows up, and a run of the workbench can be opened without it"). The folder is the record: {@code result.json} is read back into
 * the runner's own {@link RunResult}, so a run of the command line and one of the workbench are shown by one mapping.
 *
 * <p>A run id is the folder name, {@code run_<time>} or {@code check_<time>}, and nothing else: it is checked against that shape
 * before it is joined to a path, and a folder that is a link is not followed (ADR-0031).
 */
final class RunFolders {

    /** How many runs the history lists, newest first; older folders stay on disk. */
    static final int LISTED = 200;

    /** The files of a run folder the API serves, by the name the API gives them. */
    static final String REPORT = "report.html";
    static final String EFFECTIVE_CONFIG = "effective-config.yml";
    static final String LOG = "testrunner.log";

    private static final String OLDER_WARNING = "WARNING: ";
    private static final Pattern ID = Pattern.compile("(run|check)_\\d{4}-\\d{2}-\\d{2}_\\d{2}-\\d{2}-\\d{2}-\\d{3}");
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss-SSS");
    private static final ObjectMapper JSON = new ObjectMapper();

    private final Path runs;

    RunFolders(Path runs) {
        this.runs = runs;
    }

    /** Whether {@code id} has the shape of a run id. */
    static boolean isId(String id) {
        return ID.matcher(id).matches();
    }

    /** {@code run} or {@code check}, from the id. */
    static String mode(String id) {
        return id.startsWith("check_") ? StartRun.CHECK : StartRun.RUN;
    }

    /** When the run started, from the time in its id; the runner takes the id from the start instant. */
    static Instant startedOf(String id) {
        try {
            String stamp = id.substring(id.indexOf('_') + 1);
            return LocalDateTime.parse(stamp, STAMP).atZone(ZoneId.systemDefault()).toInstant();
        } catch (DateTimeParseException | IndexOutOfBoundsException e) {
            return Instant.EPOCH;
        }
    }

    /**
     * The folder of a run.
     *
     * @throws WorkbenchException {@code not-found} for an id of another shape, a folder that does not exist or is a link
     */
    Path folder(String id) {
        if (!isId(id)) {
            throw WorkbenchException.notFound("run", id);
        }
        Path folder = runs.resolve(id);
        if (!Files.isDirectory(folder, LinkOption.NOFOLLOW_LINKS)) {
            throw WorkbenchException.notFound("run", id);
        }
        return folder;
    }

    /** The ids of the runs on disk, newest first, at most {@link #LISTED}. */
    List<String> ids() {
        if (!Files.isDirectory(runs)) {
            return List.of();
        }
        try (Stream<Path> children = Files.list(runs)) {
            return children.filter(p -> Files.isDirectory(p, LinkOption.NOFOLLOW_LINKS))
                    .map(p -> p.getFileName().toString()).filter(RunFolders::isId)
                    .sorted(Comparator.<String, Instant>comparing(RunFolders::startedOf)
                            .thenComparing(Comparator.<String>naturalOrder()).reversed())
                    .limit(LISTED).toList();
        } catch (IOException e) {
            throw new IllegalStateException("The runs folder " + runs + " cannot be listed: " + e.getMessage(), e);
        }
    }

    /** A file of the run folder that the API serves, if it is there and is a regular file. */
    Optional<Path> file(String id, String name) {
        Path file = folder(id).resolve(name);
        return Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS) ? Optional.of(file) : Optional.empty();
    }

    /** The exchanges of the run, by request id. */
    RunExchanges exchanges(String id) {
        return RunExchanges.of(folder(id));
    }

    /**
     * The result the runner wrote.
     *
     * @return empty if there is no {@code result.json}: the run is still going, did not end, or was a run whose formats left
     *         {@code json} out
     * @throws WorkbenchException {@code not-found} if the run does not exist
     */
    Optional<RunResult> result(String id) {
        Path folder = folder(id);
        Path file = folder.resolve("result.json");
        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
            return Optional.empty();
        }
        try {
            return Optional.of(read(folder, JSON.readTree(Files.readAllBytes(file))));
        } catch (IOException | RuntimeException e) {
            // a half-written or foreign file is a run without a result, not a failure of the list
            return Optional.empty();
        }
    }

    // ---- result.json

    private static RunResult read(Path folder, JsonNode root) {
        Instant started = Instant.parse(root.path("started").asText());
        List<TestScriptResult> testScripts = new ArrayList<>();
        for (JsonNode node : root.path("testScripts")) {
            testScripts.add(testScript(node, started));
        }
        return new RunResult(root.path("runId").asText(folder.getFileName().toString()), folder, started,
                Duration.ofMillis(root.path("durationMs").asLong()), testScripts, Map.of());
    }

    private static TestScriptResult testScript(JsonNode node, Instant started) {
        List<String> servers = new ArrayList<>();
        node.path("fhirServers").forEach(s -> servers.add(s.asText()));
        List<PhaseResult> phases = new ArrayList<>();
        for (JsonNode phase : node.path("phases")) {
            phases.add(phase(phase));
        }
        String version = text(node, "fhirVersion");
        return new TestScriptResult(node.path("index").asInt(), node.path("suite").asText(), node.path("name").asText(),
                node.path("url").asText(""), Path.of(node.path("source").asText("")),
                version == null ? null : FhirVersion.parse(version), servers, started,
                Duration.ofMillis(node.path("durationMs").asLong()), phases);
    }

    private static PhaseResult phase(JsonNode node) {
        List<ActionResult> actions = new ArrayList<>();
        for (JsonNode action : node.path("actions")) {
            actions.add(new ActionResult(action.path("kind").asText(), action.path("description").asText(),
                    Outcome.valueOf(action.path("outcome").asText()), text(action, "message"), text(action, "requestId"),
                    action.path("warning").asBoolean()));
        }
        List<PhaseMessage> messages = new ArrayList<>();
        for (JsonNode message : node.path("messages")) {
            if (message.isTextual()) {
                olderMessage(message.asText(), actions).ifPresent(messages::add);
            } else {
                messages.add(new PhaseMessage(message.path("text").asText(), message.path("warning").asBoolean(),
                        text(message, "requestId"), text(message, "fixture")));
            }
        }
        return new PhaseResult(PhaseKind.valueOf(node.path("kind").asText()), node.path("name").asText(),
                Outcome.valueOf(node.path("outcome").asText()), Duration.ofMillis(node.path("durationMs").asLong()),
                node.path("assertionCount").asInt(), actions, messages);
    }

    /**
     * A message of a run made before messages had parts: a text, with a mark if it is a warning. The messages of the actions
     * were among them; they are with their actions.
     */
    private static Optional<PhaseMessage> olderMessage(String line, List<ActionResult> actions) {
        boolean warning = line.startsWith(OLDER_WARNING);
        String text = warning ? line.substring(OLDER_WARNING.length()) : line;
        return actions.stream().anyMatch(a -> text.equals(a.message())) ? Optional.empty()
                : Optional.of(new PhaseMessage(text, warning, null, null));
    }

    @Nullable
    private static String text(JsonNode node, String field) {
        JsonNode value = node.path(field);
        return value.isMissingNode() || value.isNull() ? null : value.asText();
    }

    /** The text of a file, UTF-8, cut at {@code limit} characters. */
    static String readText(Path file, int limit) {
        try {
            String text = Files.readString(file, StandardCharsets.UTF_8);
            return text.length() > limit ? text.substring(0, limit) : text;
        } catch (IOException e) {
            throw new IllegalStateException("Cannot read " + file + ": " + e.getMessage(), e);
        }
    }
}
