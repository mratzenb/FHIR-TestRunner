package at.hl7.testing.runner.core.report;

import jakarta.annotation.Nonnull;
import jakarta.annotation.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * The exchanges of a run folder: what the communication log of a run holds, found by request id, so that a report or a
 * user interface can point from a request id to the bytes exchanged. The folders are
 * {@code communication/<NN>_<TestScript>/<REQ-id>_<METHOD>_<path>}; a run made by the command line has them as well as
 * one made by any other application, and a run that was made without a communication log has none.
 *
 * <p>The index is a snapshot of the folder when {@link #of} was called.
 */
public final class RunExchanges {

    /** The folder of the communication log in the run folder. */
    public static final String COMMUNICATION = "communication";

    private static final Logger log = LoggerFactory.getLogger(RunExchanges.class);
    private static final Pattern REQUEST_ID = Pattern.compile("REQ-[0-9]+");

    private final Path runDirectory;
    private final Map<String, Path> folders;

    private RunExchanges(Path runDirectory, Map<String, Path> folders) {
        this.runDirectory = runDirectory;
        this.folders = folders;
    }

    /**
     * Indexes the exchanges in the communication log of a run; none if the log is off, nothing was sent or the folder
     * does not exist.
     */
    @Nonnull
    public static RunExchanges of(@Nonnull Path runDirectory) {
        Map<String, Path> folders = new TreeMap<>();
        Path communication = runDirectory.resolve(COMMUNICATION);
        if (Files.isDirectory(communication)) {
            try (Stream<Path> paths = Files.walk(communication, 2)) {
                paths.filter(Files::isDirectory).forEach(folder -> {
                    String name = folder.getFileName().toString();
                    int end = name.indexOf('_');
                    if (name.startsWith("REQ-") && end > 0 && REQUEST_ID.matcher(name.substring(0, end)).matches()) {
                        folders.put(name.substring(0, end), folder);
                    }
                });
            } catch (IOException e) {
                log.debug("Cannot list {}: {}", communication, e.toString());
            }
        }
        return new RunExchanges(runDirectory, folders);
    }

    /**
     * The folder of every exchange, relative to the run folder with {@code /}, by request id in order; empty if there
     * are none.
     */
    @Nonnull
    public Map<String, String> folders() {
        Map<String, String> relative = new TreeMap<>();
        folders.forEach((id, folder) -> relative.put(id, runDirectory.relativize(folder).toString().replace('\\', '/')));
        return relative;
    }

    /** Whether no exchange was written. */
    public boolean isEmpty() {
        return folders.isEmpty();
    }

    /** The exchange sent as {@code requestId}, e.g. {@code REQ-0007}; empty if the run has none of that id. */
    @Nonnull
    public Optional<Exchange> find(@Nonnull String requestId) {
        Path folder = folders.get(requestId);
        if (folder == null) {
            return Optional.empty();
        }
        List<Path> bodies = new ArrayList<>();
        try (Stream<Path> files = Files.list(folder)) {
            files.filter(Files::isRegularFile).filter(f -> f.getFileName().toString().contains(".body."))
                    .sorted().forEach(bodies::add);
        } catch (IOException e) {
            log.debug("Cannot list {}: {}", folder, e.toString());
        }
        return Optional.of(new Exchange(requestId, runDirectory.relativize(folder).toString().replace('\\', '/'),
                folder, file(folder, "request.http"), file(folder, "response.http"), file(folder, "error.txt"),
                bodies));
    }

    private static Path file(Path folder, String name) {
        Path file = folder.resolve(name);
        return Files.isRegularFile(file) ? file : null;
    }

    /**
     * One exchange as the communication log wrote it. The files are not read until asked for.
     *
     * @param requestId    e.g. {@code REQ-0007}
     * @param folder       the folder relative to the run folder, with {@code /}
     * @param directory    the folder
     * @param requestFile  {@code request.http}: request line, headers and body as sent; {@code null} if it is missing
     * @param responseFile {@code response.http}: status line, headers and body as received; {@code null} if no response
     *                     came
     * @param errorFile    {@code error.txt}: why no response came; {@code null} if one did
     * @param bodyFiles    the bodies that are no text, byte for byte ({@code request.body.pdf}, …)
     */
    public record Exchange(@Nonnull String requestId, @Nonnull String folder, @Nonnull Path directory,
                           @Nullable Path requestFile, @Nullable Path responseFile, @Nullable Path errorFile,
                           @Nonnull List<Path> bodyFiles) {

        public Exchange {
            bodyFiles = List.copyOf(bodyFiles);
        }

        /** The request as sent; empty if the file is missing. */
        @Nonnull
        public String request() {
            return read(requestFile);
        }

        /** The response as received; empty if none came. */
        @Nonnull
        public String response() {
            return read(responseFile);
        }

        /** Why no response came; empty if one did. */
        @Nonnull
        public String error() {
            return read(errorFile);
        }

        private static String read(Path file) {
            if (file == null) {
                return "";
            }
            try {
                return Files.readString(file, StandardCharsets.UTF_8);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
    }
}
