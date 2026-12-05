package at.hl7.testing.runner.lab;

import at.hl7.testing.runner.testsupport.SampleData;
import org.junit.jupiter.api.Assumptions;

import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The FHIR server of the lab: a HAPI FHIR server with the HL7 AT Core R4 profiles installed.
 *
 * <p>Which server: the one named by the system property {@value #BASE_URL_PROPERTY} or the environment variable
 * {@value #BASE_URL_ENV}, otherwise the lab's own on {@code http://localhost:8090/fhir}. The lab's own is started with
 * {@code docker compose} (testrunner-server-lab/docker-compose.yml) when it is not running, unless
 * {@code -Dlab.autostart=false}. It is left running: starting takes ~30 s, so the next run finds it. {@link #down()}
 * removes it. A server that cannot be reached, or that has no AT Core profiles, skips the lab tests with the reason.
 */
public final class LabServer {

    public static final String BASE_URL_PROPERTY = "lab.fhir-base-url";
    public static final String BASE_URL_ENV = "LAB_FHIR_BASE_URL";
    /** The profile the lab server must know; one of the 16 of {@code testdata/r4/Profiles}. */
    public static final String AT_CORE_PATIENT = "https://fhir.hl7.at/core/r4/StructureDefinition/at-core-patient";

    private static final Duration START_TIMEOUT = Duration.ofMinutes(4);
    private static final Duration PULL_AND_CREATE_TIMEOUT = Duration.ofMinutes(10);
    private static final Pattern TOTAL = Pattern.compile("\"total\"\\s*:\\s*(\\d+)");
    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();

    private static LabServer instance;
    private static String unavailable;

    private final URI baseUrl;

    private LabServer(URI baseUrl) {
        this.baseUrl = baseUrl;
    }

    /**
     * The lab server, started if need be. Skips the calling test (JUnit assumption) with the reason if there is none,
     * so a build without Docker stays green.
     */
    public static synchronized LabServer connect() {
        if (instance == null && unavailable == null) {
            try {
                instance = resolve();
            } catch (IllegalStateException e) {
                unavailable = e.getMessage();
            }
        }
        Assumptions.assumeTrue(instance != null, () -> unavailable);
        return instance;
    }

    /** The FHIR base URL without a trailing slash, e.g. {@code http://localhost:8090/fhir}. */
    public URI baseUrl() {
        return baseUrl;
    }

    /** The URL of {@code path} below the FHIR base, e.g. {@code Patient/123} or {@code Patient?family=Bucher}. */
    public URI url(String path) {
        return URI.create(baseUrl + "/" + path.replaceFirst("^/+", ""));
    }

    private static LabServer resolve() {
        String configured = configured();
        URI base = URI.create(configured != null ? configured : defaultBaseUrl());
        String problem = problem(base);
        if (problem != null && configured == null && Boolean.parseBoolean(System.getProperty("lab.autostart", "true"))) {
            System.out.println("[lab] " + problem + " - starting the lab server (docker compose up -d hapi)");
            up();
            problem = problem(base);
            if (problem == null && Boolean.getBoolean("lab.stop-after-run")) {
                Runtime.getRuntime().addShutdownHook(new Thread(LabServer::stopQuietly, "lab-server-stop"));
            }
        }
        if (problem != null) {
            throw new IllegalStateException(problem + ". Start the lab server with the run configuration 'Lab: HAPI up'"
                    + " or `docker compose -f testrunner-server-lab/docker-compose.yml up -d hapi`, or name another"
                    + " server with -D" + BASE_URL_PROPERTY + "=<base url>");
        }
        return new LabServer(base);
    }

    private static String configured() {
        String value = System.getProperty(BASE_URL_PROPERTY, System.getenv(BASE_URL_ENV));
        return value == null || value.isBlank() ? null : value.trim().replaceFirst("/+$", "");
    }

    private static String defaultBaseUrl() {
        String port = System.getenv("LAB_HAPI_PORT");
        return "http://localhost:" + (port == null || port.isBlank() ? "8090" : port.trim()) + "/fhir";
    }

    /**
     * Whether {@code base} is a FHIR server that knows the AT Core profiles.
     *
     * @return what is wrong, {@code null} if nothing
     */
    static String problem(URI base) {
        try {
            HttpResponse<String> metadata = get(base + "/metadata");
            if (metadata.statusCode() != 200) {
                return base + "/metadata answered " + metadata.statusCode();
            }
            HttpResponse<String> profiles = get(base + "/StructureDefinition?url=" + AT_CORE_PATIENT + "&_summary=count");
            Matcher total = TOTAL.matcher(profiles.body());
            if (profiles.statusCode() != 200 || !total.find() || Integer.parseInt(total.group(1)) < 1) {
                return base + " is a FHIR server, but does not know the AT Core profiles (" + AT_CORE_PATIENT
                        + "); the lab server installs them when it starts";
            }
            return null;
        } catch (IOException e) {
            return "No FHIR server at " + base + " (" + (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage()) + ")";
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return "Interrupted while looking for the FHIR server at " + base;
        }
    }

    private static HttpResponse<String> get(String url) throws IOException, InterruptedException {
        return HTTP.send(HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(10))
                .header("Accept", "application/fhir+json").GET().build(), HttpResponse.BodyHandlers.ofString());
    }

    /** Starts the lab server (a no-op if it runs) and returns when it answers with the AT Core profiles installed. */
    public static void up() {
        exec(compose("up", "-d", "hapi"), PULL_AND_CREATE_TIMEOUT);
        URI base = URI.create(defaultBaseUrl());
        Instant deadline = Instant.now().plus(START_TIMEOUT);
        Instant lastNote = Instant.now();
        String problem = problem(base);
        while (problem != null) {
            if (Instant.now().isAfter(deadline)) {
                throw new IllegalStateException("The lab server did not come up in " + START_TIMEOUT.toMinutes()
                        + " minutes: " + problem + " (docker compose -f " + composeFile() + " logs hapi)");
            }
            if (Duration.between(lastNote, Instant.now()).toSeconds() >= 15) {
                System.out.println("[lab] waiting for " + base + " ...");
                lastNote = Instant.now();
            }
            sleep(3000);
            problem = problem(base);
        }
        System.out.println("[lab] ready: " + base + "  (web UI " + base.resolve("/") + ")");
    }

    /** Removes the lab server and its data; the next {@link #up()} installs the profiles again. */
    public static void down() {
        exec(compose("down", "-v"), Duration.ofMinutes(2));
    }

    /** {@link #down()} for a shutdown hook: a failure is reported, not thrown. */
    private static void stopQuietly() {
        try {
            down();
        } catch (RuntimeException e) {
            System.err.println("[lab] could not stop the lab server: " + e.getMessage());
        }
    }

    /** Prints whether the lab server answers. */
    static void status() {
        URI base = URI.create(configured() != null ? configured() : defaultBaseUrl());
        String problem = problem(base);
        System.out.println(problem == null ? "[lab] ready: " + base : "[lab] " + problem);
    }

    private static List<String> compose(String... arguments) {
        List<String> command = new ArrayList<>(List.of(docker(), "compose", "-f", composeFile().toString()));
        command.addAll(List.of(arguments));
        return command;
    }

    private static Path composeFile() {
        return SampleData.root().getParent().resolve("testrunner-server-lab").resolve("docker-compose.yml");
    }

    /**
     * The docker command: {@code -Dlab.docker}, {@code LAB_DOCKER}, the PATH, then the places the usual installations
     * use. A development tool started from the dock or the menu has a short PATH that lacks the Docker CLI of
     * Rancher Desktop, Docker Desktop or Homebrew, which the terminal finds.
     */
    private static String docker() {
        String configured = System.getProperty("lab.docker", System.getenv("LAB_DOCKER"));
        if (configured != null && !configured.isBlank()) {
            return configured;
        }
        List<Path> candidates = new ArrayList<>();
        for (String dir : System.getenv().getOrDefault("PATH", "").split(File.pathSeparator)) {
            if (!dir.isBlank()) {
                candidates.add(Path.of(dir, "docker"));
            }
        }
        Path home = Path.of(System.getProperty("user.home"));
        candidates.add(home.resolve(".rd/bin/docker"));
        candidates.add(Path.of("/usr/local/bin/docker"));
        candidates.add(Path.of("/opt/homebrew/bin/docker"));
        candidates.add(Path.of("/usr/bin/docker"));
        return candidates.stream().filter(Files::isExecutable).findFirst().map(Path::toString)
                .orElseThrow(() -> new IllegalStateException("The docker command was not found (looked on the PATH and in"
                        + " the usual places); name it with -Dlab.docker=/path/to/docker, or start the lab server in a"
                        + " terminal"));
    }

    private static void exec(List<String> command, Duration timeout) {
        System.out.println("[lab] " + String.join(" ", command));
        try {
            Process process = new ProcessBuilder(command).inheritIO().start();
            if (!process.waitFor(timeout.toSeconds(), TimeUnit.SECONDS)) {
                process.destroyForcibly();
                throw new IllegalStateException(command.get(0) + " did not finish in " + timeout.toMinutes() + " minutes");
            }
            if (process.exitValue() != 0) {
                throw new IllegalStateException(String.join(" ", command) + " failed with exit code " + process.exitValue());
            }
        } catch (IOException e) {
            throw new IllegalStateException("Cannot run " + command.get(0) + ": " + e.getMessage(), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while running " + command.get(0), e);
        }
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted", e);
        }
    }
}
