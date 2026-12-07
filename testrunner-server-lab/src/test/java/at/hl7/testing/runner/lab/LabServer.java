package at.hl7.testing.runner.lab;

import at.hl7.testing.runner.core.model.FhirVersion;
import at.hl7.testing.runner.testsupport.SampleData;
import org.junit.jupiter.api.Assumptions;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The FHIR servers of the lab: a HAPI FHIR server per FHIR version (R4 and R5), each with the HL7 AT Core profiles of
 * its version installed.
 *
 * <p>Which server: for R4 the one named by the system property {@value #BASE_URL_PROPERTY} or the environment variable
 * {@value #BASE_URL_ENV}, for R5 {@value #R5_BASE_URL_PROPERTY} or {@value #R5_BASE_URL_ENV}; otherwise the lab's own on
 * {@code http://localhost:8090/fhir} (R4) and {@code http://localhost:8091/fhir} (R5). The lab's own are started with
 * {@code docker compose} (testrunner-server-lab/docker-compose.yml) when they are not running, unless
 * {@code -Dlab.autostart=false}, and are left running: starting takes ~30 s, so the next run finds them.
 * {@link #down()} removes them. A server that cannot be reached, that speaks another FHIR version, or that has no AT Core
 * profiles skips the lab tests of its version with the reason.
 */
public final class LabServer {

    public static final String BASE_URL_PROPERTY = "lab.fhir-base-url";
    public static final String BASE_URL_ENV = "LAB_FHIR_BASE_URL";
    public static final String R5_BASE_URL_PROPERTY = "lab.r5.fhir-base-url";
    public static final String R5_BASE_URL_ENV = "LAB_R5_FHIR_BASE_URL";
    /** The id of the AT Core Patient profile, which the lab server of every version must know. */
    public static final String AT_CORE_PATIENT = "at-core-patient";

    private static final Duration START_TIMEOUT = Duration.ofMinutes(4);
    private static final Duration PULL_AND_CREATE_TIMEOUT = Duration.ofMinutes(10);
    /**
     * HAPI builds its CapabilityStatement (2 to 4 MB) on the first request, which took up to a minute with both lab
     * servers starting on 2 CPUs. Waiting for that one request is better than asking again every few seconds: HAPI may
     * go on working on each request that is given up on.
     */
    private static final Duration METADATA_TIMEOUT = Duration.ofMinutes(3);
    private static final Pattern TOTAL = Pattern.compile("\"total\"\\s*:\\s*(\\d+)");
    private static final Pattern FHIR_VERSION = Pattern.compile("\"fhirVersion\"\\s*:\\s*\"([^\"]+)\"");
    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();

    /** What differs between the servers of the versions: the compose services, the port and the way to name another server. */
    private record Target(FhirVersion version, String service, String packager, int defaultPort, String portEnvironment,
                          String urlProperty, String urlEnvironment) {
    }

    private static final Map<FhirVersion, Target> TARGETS = new EnumMap<>(FhirVersion.class);

    static {
        TARGETS.put(FhirVersion.R4, new Target(FhirVersion.R4, "hapi", "at-core-package", 8090, "LAB_HAPI_PORT",
                BASE_URL_PROPERTY, BASE_URL_ENV));
        TARGETS.put(FhirVersion.R5, new Target(FhirVersion.R5, "hapi-r5", "at-core-package-r5", 8091,
                "LAB_HAPI_R5_PORT", R5_BASE_URL_PROPERTY, R5_BASE_URL_ENV));
    }

    private static final Map<FhirVersion, LabServer> INSTANCES = new EnumMap<>(FhirVersion.class);
    private static final Map<FhirVersion, String> UNAVAILABLE = new EnumMap<>(FhirVersion.class);
    /** The versions whose server this JVM started: they are removed at its end with {@code lab.stop-after-run}. */
    private static final Set<FhirVersion> STARTED_BY_THIS_RUN = EnumSet.noneOf(FhirVersion.class);
    private static boolean stopHookRegistered;

    private final Target target;
    private final URI baseUrl;

    private LabServer(Target target, URI baseUrl) {
        this.target = target;
        this.baseUrl = baseUrl;
    }

    /** The R4 lab server, started if need be; see {@link #connect(FhirVersion)}. */
    public static LabServer connect() {
        return connect(FhirVersion.R4);
    }

    /**
     * The lab server of a FHIR version, started if need be. Skips the calling test (JUnit assumption) with the reason if
     * there is none, so a build without Docker stays green.
     *
     * @throws IllegalArgumentException if the lab has no server for the version (it has R4 and R5)
     */
    public static synchronized LabServer connect(FhirVersion version) {
        Target target = target(version);
        if (!INSTANCES.containsKey(version) && !UNAVAILABLE.containsKey(version)) {
            try {
                INSTANCES.put(version, resolve(target));
            } catch (IllegalStateException e) {
                UNAVAILABLE.put(version, e.getMessage());
            }
        }
        Assumptions.assumeTrue(INSTANCES.containsKey(version), () -> UNAVAILABLE.get(version));
        return INSTANCES.get(version);
    }

    /** The FHIR versions the lab has a server for. */
    public static Set<FhirVersion> versions() {
        return TARGETS.keySet();
    }

    private static Target target(FhirVersion version) {
        Target target = TARGETS.get(version);
        if (target == null) {
            throw new IllegalArgumentException("The lab has servers for " + TARGETS.keySet() + ", not for " + version);
        }
        return target;
    }

    public FhirVersion version() {
        return target.version();
    }

    /** The FHIR base URL without a trailing slash, e.g. {@code http://localhost:8090/fhir}. */
    public URI baseUrl() {
        return baseUrl;
    }

    /** The URL of {@code path} below the FHIR base, e.g. {@code Patient/123} or {@code Patient?family=Bucher}. */
    public URI url(String path) {
        return URI.create(baseUrl + "/" + path.replaceFirst("^/+", ""));
    }

    /** {@code testdata/r4} or {@code testdata/r5}: the profiles, Example Instances and TestScripts of AT Core. */
    public Path testdata() {
        return testdata(target.version());
    }

    static Path testdata(FhirVersion version) {
        return SampleData.root().resolve(version.name().toLowerCase(Locale.ROOT));
    }

    /** The Example Instances of AT Core of this version. */
    public Path exampleInstances() {
        return testdata().resolve("Example_Instances");
    }

    /**
     * The canonical URL of an AT Core profile of this version, e.g. {@code atCoreProfile("at-core-patient")} is
     * {@code https://fhir.hl7.at/core/r5/StructureDefinition/at-core-patient} on the R5 server.
     */
    public String atCoreProfile(String id) {
        return atCoreProfile(target.version(), id);
    }

    static String atCoreProfile(FhirVersion version, String id) {
        return "https://fhir.hl7.at/core/" + version.name().toLowerCase(Locale.ROOT) + "/StructureDefinition/" + id;
    }

    private static LabServer resolve(Target target) {
        String configured = configured(target);
        URI base = URI.create(configured != null ? configured : defaultBaseUrl(target));
        String problem = problem(target.version(), base);
        if (problem != null && configured == null && Boolean.parseBoolean(System.getProperty("lab.autostart", "true"))) {
            System.out.println("[lab] " + problem + " - starting the lab server (docker compose up -d " + target.service() + ")");
            up(List.of(target.version()));
            problem = problem(target.version(), base);
            if (problem == null) {
                startedByThisRun(target.version());
            }
        }
        if (problem != null) {
            throw new IllegalStateException(problem + ". Start the lab server with the run configuration 'Lab: HAPI up'"
                    + " or `docker compose -f testrunner-server-lab/docker-compose.yml up -d " + target.service() + "`,"
                    + " or name another server with -D" + target.urlProperty() + "=<base url>");
        }
        return new LabServer(target, base);
    }

    private static String configured(Target target) {
        String value = System.getProperty(target.urlProperty(), System.getenv(target.urlEnvironment()));
        return value == null || value.isBlank() ? null : value.trim().replaceFirst("/+$", "");
    }

    private static String defaultBaseUrl(Target target) {
        String port = System.getenv(target.portEnvironment());
        return "http://localhost:" + (port == null || port.isBlank() ? target.defaultPort() : port.trim()) + "/fhir";
    }

    /**
     * Whether {@code base} is a FHIR server of the version that knows the AT Core profiles of that version.
     *
     * @return what is wrong, {@code null} if nothing
     */
    static String problem(FhirVersion version, URI base) {
        try {
            HttpResponse<String> metadata = get(base + "/metadata", METADATA_TIMEOUT);
            if (metadata.statusCode() != 200) {
                return base + "/metadata answered " + metadata.statusCode();
            }
            Matcher spoken = FHIR_VERSION.matcher(metadata.body());
            String actual = spoken.find() ? spoken.group(1) : null;
            if (actual == null || !actual.startsWith(version.majorMinor())) {
                return base + " speaks FHIR " + (actual == null ? "of no version I can read" : actual) + ", the lab needs "
                        + version + " (" + version.release() + ") there";
            }
            String patientProfile = atCoreProfile(version, AT_CORE_PATIENT);
            HttpResponse<String> profiles = get(base + "/StructureDefinition?url=" + patientProfile + "&_summary=count",
                    Duration.ofSeconds(10));
            Matcher total = TOTAL.matcher(profiles.body());
            if (profiles.statusCode() != 200 || !total.find() || Integer.parseInt(total.group(1)) < 1) {
                return base + " is a FHIR server, but does not know the AT Core profiles (" + patientProfile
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

    private static HttpResponse<String> get(String url, Duration timeout) throws IOException, InterruptedException {
        return HTTP.send(HttpRequest.newBuilder(URI.create(url)).timeout(timeout)
                .header("Accept", "application/fhir+json").GET().build(), HttpResponse.BodyHandlers.ofString());
    }

    /**
     * Starts the lab servers of these versions (a no-op for those that run) and returns when each answers with the AT Core
     * profiles of its version installed. They start side by side; the first start of each takes ~30 s.
     */
    public static void up(Collection<FhirVersion> versions) {
        List<Target> targets = versions.stream().map(LabServer::target).toList();
        List<String> command = compose("up", "-d");
        targets.forEach(target -> command.add(target.service()));
        exec(command, PULL_AND_CREATE_TIMEOUT);
        targets.forEach(LabServer::awaitReady);
    }

    private static void awaitReady(Target target) {
        URI base = URI.create(defaultBaseUrl(target));
        Instant deadline = Instant.now().plus(START_TIMEOUT);
        Instant lastNote = Instant.now();
        String problem = problem(target.version(), base);
        while (problem != null) {
            if (Instant.now().isAfter(deadline)) {
                throw new IllegalStateException("The lab server for " + target.version() + " did not come up in "
                        + START_TIMEOUT.toMinutes() + " minutes: " + problem + " (docker compose -f " + composeFile()
                        + " logs " + target.service() + ")");
            }
            if (Duration.between(lastNote, Instant.now()).toSeconds() >= 15) {
                System.out.println("[lab] waiting for " + base + " ...");
                lastNote = Instant.now();
            }
            sleep(3000);
            problem = problem(target.version(), base);
        }
        System.out.println("[lab] ready (" + target.version() + "): " + base + "  (web UI " + base.resolve("/") + ")");
    }

    /** Removes the lab servers of all versions and their data; the next {@link #up} installs the profiles again. */
    public static void down() {
        exec(compose("down", "-v"), Duration.ofMinutes(2));
    }

    /**
     * Removes the lab servers of these versions and their data; the servers of the other versions keep running. When no
     * lab container is left, the network and the volumes of the lab go too.
     */
    public static void down(Collection<FhirVersion> versions) {
        if (versions.containsAll(TARGETS.keySet())) {
            down();
            return;
        }
        List<String> command = compose("rm", "--stop", "--force", "--volumes");
        versions.stream().map(LabServer::target).forEach(target -> {
            command.add(target.service());
            command.add(target.packager());
        });
        exec(command, Duration.ofMinutes(2));
        if (capture(compose("ps", "--all", "--quiet")).isBlank()) {
            down();
        }
    }

    /** What this run started goes again when the run ends ({@code lab.stop-after-run}); a server that ran stays. */
    private static synchronized void startedByThisRun(FhirVersion version) {
        STARTED_BY_THIS_RUN.add(version);
        if (Boolean.getBoolean("lab.stop-after-run") && !stopHookRegistered) {
            stopHookRegistered = true;
            Runtime.getRuntime().addShutdownHook(new Thread(LabServer::stopQuietly, "lab-server-stop"));
        }
    }

    /** {@link #down(Collection)} of what this run started, for a shutdown hook: a failure is reported, not thrown. */
    private static void stopQuietly() {
        try {
            Set<FhirVersion> started;
            synchronized (LabServer.class) {
                started = EnumSet.copyOf(STARTED_BY_THIS_RUN);
            }
            down(started);
        } catch (RuntimeException e) {
            System.err.println("[lab] could not stop the lab server: " + e.getMessage());
        }
    }

    /** Prints whether the lab servers of these versions answer. */
    static void status(Collection<FhirVersion> versions) {
        for (FhirVersion version : versions) {
            Target target = target(version);
            String configured = configured(target);
            URI base = URI.create(configured != null ? configured : defaultBaseUrl(target));
            String problem = problem(version, base);
            System.out.println(problem == null ? "[lab] ready (" + version + "): " + base : "[lab] " + version + ": " + problem);
        }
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
            // the output goes through System.out: a child that inherits the file descriptors writes past the test
            // runner's stream handling, which Maven reports as a corrupted channel (at the latest in the shutdown hook)
            Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
            Thread output = new Thread(() -> {
                try (BufferedReader reader = new BufferedReader(
                        new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
                    reader.lines().forEach(System.out::println);
                } catch (IOException e) {
                    // the process ended; nothing more to show
                }
            }, "lab-docker-output");
            output.setDaemon(true);
            output.start();
            if (!process.waitFor(timeout.toSeconds(), TimeUnit.SECONDS)) {
                process.destroyForcibly();
                throw new IllegalStateException(command.get(0) + " did not finish in " + timeout.toMinutes() + " minutes");
            }
            output.join(2000);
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

    /** Runs a command and returns what it printed; a failure is an {@link IllegalStateException}. */
    private static String capture(List<String> command) {
        try {
            Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
            String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            if (process.waitFor() != 0) {
                throw new IllegalStateException(String.join(" ", command) + " failed: " + output.strip());
            }
            return output;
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
