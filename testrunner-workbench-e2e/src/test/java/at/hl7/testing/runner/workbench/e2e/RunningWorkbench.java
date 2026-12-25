package at.hl7.testing.runner.workbench.e2e;

import at.hl7.testing.runner.testsupport.FakePackageServer;
import at.hl7.testing.runner.testsupport.FakeValidatorServer;
import at.hl7.testing.runner.testsupport.InMemoryFhirServer;
import at.hl7.testing.runner.testsupport.InMemoryFhirServer.Answer;
import at.hl7.testing.runner.workbench.web.WorkbenchApplication;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ConfigurableApplicationContext;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

/**
 * The workbench as an application in this JVM, on a free port, with a workspace and a package registry of its own and a FHIR
 * server behind it – the same bundle and the same security as the executable jar, and the test doubles of
 * {@code testrunner-test-support} within reach. One per test run; tests keep apart by the names they use ({@link #unique}).
 */
final class RunningWorkbench {

    static final String TOKEN = "e2e-token-0123456789";
    static final String PATIENT = """
            {"resourceType":"Patient","id":"pat-1","active":true,"name":[{"family":"Bucher","given":["Anna"]}],
             "birthDate":"1990-12-24"}""";

    private static RunningWorkbench instance;
    private static final AtomicInteger COUNTER = new AtomicInteger();
    private static final ObjectMapper JSON = new ObjectMapper();

    final Path workspace;
    final InMemoryFhirServer fhir;
    final FakePackageServer packages;
    final int port;
    private final Path folder;
    private final ConfigurableApplicationContext context;
    private final HttpClient client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build();
    private FakeValidatorServer validator;

    private RunningWorkbench() {
        try {
            folder = Files.createTempDirectory("workbench-e2e").toRealPath();
            workspace = Files.createDirectories(folder.resolve("workspace"));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        fhir = InMemoryFhirServer.start("4.0.1");
        fhir.on("GET", "/Patient/pat-1", Answer.json(200, PATIENT));
        packages = FakePackageServer.start();
        context = SpringApplication.run(WorkbenchApplication.class,
                "--server.port=0", "--spring.main.banner-mode=off", "--workbench.token=" + TOKEN,
                "--workbench.workspace=" + workspace, "--workbench.packages.cache-dir=" + folder.resolve("packages"),
                "--workbench.packages.registry=" + packages.registry(), "--workbench.packages.ci-build=" + packages.ciBuild());
        port = Integer.parseInt(context.getEnvironment().getRequiredProperty("local.server.port"));
        Runtime.getRuntime().addShutdownHook(new Thread(this::close));
    }

    static synchronized RunningWorkbench get() {
        if (instance == null) {
            instance = new RunningWorkbench();
        }
        return instance;
    }

    /** An id that no other test uses. */
    static String unique(String prefix) {
        return prefix + "-" + COUNTER.incrementAndGet();
    }

    /** The address, as the application prints it at start: with the token, which the first request turns into a cookie. */
    String link() {
        return "http://127.0.0.1:" + port + "/?token=" + TOKEN;
    }

    String url(String path) {
        return "http://127.0.0.1:" + port + path;
    }

    /** A validator that is already running, as a person starts one; not started before a test needs it. */
    synchronized FakeValidatorServer validator() {
        if (validator == null) {
            try {
                validator = FakeValidatorServer.start(Files.createDirectories(folder.resolve("validator")));
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
        return validator;
    }

    /** What the workbench answered. */
    record Reply(int status, String body) {

        JsonNode json() {
            try {
                return JSON.readTree(body);
            } catch (IOException e) {
                throw new AssertionError("Not JSON: " + body, e);
            }
        }
    }

    /** A request to the API, for what a test needs to be there before it opens the page; the page is what is tested. */
    Reply api(String method, String path, Object body) {
        try {
            HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(url("/api/v1" + path)))
                    .header("Cookie", "workbench-token=" + TOKEN).method(method, body == null
                            ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(
                            body instanceof String text ? text : JSON.writeValueAsString(body)));
            if (body != null) {
                request.header("Content-Type", "application/json");
            }
            HttpResponse<String> response = client.send(request.build(), HttpResponse.BodyHandlers.ofString());
            return new Reply(response.statusCode(), response.body());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    /** A suite of the workspace – its folder is {@code <workspace>/<name>} – and the path of its folder. */
    Path suite(String name, String fhirVersion) {
        Reply created = api("POST", "/suites", Map.of("name", name, "path", name, "fhirVersion", fhirVersion,
                "igs", List.of()));
        if (created.status() != 201) {
            throw new AssertionError("The suite was not created: " + created);
        }
        return workspace.resolve(name);
    }

    /** A server profile for the FHIR server of this run. */
    void server(String id) {
        Reply created = api("POST", "/servers", Map.of("id", id, "name", id, "baseUrl", fhir.baseUrl(), "headers", Map.of(),
                "fhirVersion", "R4"));
        if (created.status() != 201) {
            throw new AssertionError("The server was not created: " + created);
        }
    }

    private synchronized void close() {
        context.close();
        fhir.close();
        packages.close();
        if (validator != null) {
            validator.close();
        }
        try (Stream<Path> files = Files.walk(folder)) {
            files.sorted(Comparator.reverseOrder()).forEach(f -> f.toFile().delete());
        } catch (IOException e) {
            // a temporary folder that stays is not a failure
        }
    }
}
