package at.hl7.testing.runner.workbench.web;

import at.hl7.testing.runner.testsupport.FakePackageServer;
import at.hl7.testing.runner.testsupport.InMemoryFhirServer;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

/**
 * The workbench as an application on a random port, with a workspace and a package registry of the tests' own. Every test
 * class that extends this shares one Spring context, so a test makes its own entities under names of its own
 * ({@link #unique}); real HTTP, with the access token as the cookie the printed link sets.
 */
@SpringBootTest(classes = WorkbenchApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
abstract class WebTestSupport {

    static final String TOKEN = "test-token-0123456789";
    static final ObjectMapper JSON = new ObjectMapper();
    static final Path WORKSPACE;
    static final Path CACHE;
    static final FakePackageServer PACKAGES = FakePackageServer.start();
    private static final AtomicInteger COUNTER = new AtomicInteger();

    static {
        try {
            WORKSPACE = Files.createTempDirectory("workbench-web-test-workspace");
            CACHE = Files.createTempDirectory("workbench-web-test-cache");
        } catch (IOException e) {
            throw new ExceptionInInitializerError(e);
        }
        PACKAGES.publish("example.ig", "1.0.0", FakePackageServer.archive("example.ig", "1.0.0", "4.0.1", Map.of(),
                Map.of("StructureDefinition-example-patient.json", """
                        {"resourceType":"StructureDefinition","id":"example-patient",
                         "url":"http://example.org/fhir/StructureDefinition/example-patient","name":"ExamplePatient",
                         "status":"active","kind":"resource","abstract":false,"type":"Patient",
                         "derivation":"constraint","snapshot":{"element":[{"id":"Patient"}]}}""")));
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            PACKAGES.close();
            for (Path folder : new Path[]{WORKSPACE, CACHE}) {
                try (Stream<Path> files = Files.walk(folder)) {
                    files.sorted(Comparator.reverseOrder()).forEach(f -> f.toFile().delete());
                } catch (IOException e) {
                    // a temporary folder that stays is not a failure
                }
            }
        }));
    }

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("workbench.token", () -> TOKEN);
        registry.add("workbench.workspace", WORKSPACE::toString);
        registry.add("workbench.packages.cache-dir", CACHE::toString);
        registry.add("workbench.packages.registry", () -> PACKAGES.registry().toString());
        registry.add("workbench.packages.ci-build", () -> PACKAGES.ciBuild().toString());
    }

    @LocalServerPort
    int port;

    final HttpClient client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build();

    /** An id that no other test of the shared workspace uses. */
    static String unique(String prefix) {
        return prefix + "-" + COUNTER.incrementAndGet();
    }

    /** What came back. */
    record Response(int status, Map<String, List<String>> headers, String body) {

        JsonNode json() {
            try {
                return JSON.readTree(body);
            } catch (IOException e) {
                throw new AssertionError("Not JSON: " + body, e);
            }
        }

        String header(String name) {
            return headers.entrySet().stream().filter(h -> h.getKey().equalsIgnoreCase(name))
                    .map(h -> h.getValue().getFirst()).findFirst().orElse(null);
        }
    }

    String url(String path) {
        return "http://127.0.0.1:" + port + path;
    }

    Response send(String method, String path, String body) {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(url(path)))
                .header("Cookie", "workbench-token=" + TOKEN)
                .method(method, body == null ? HttpRequest.BodyPublishers.noBody()
                        : HttpRequest.BodyPublishers.ofString(body));
        if (body != null) {
            request.header("Content-Type", "application/json");
        }
        try {
            HttpResponse<String> response = client.send(request.build(), HttpResponse.BodyHandlers.ofString());
            return new Response(response.statusCode(), response.headers().map(), response.body());
        } catch (IOException e) {
            throw new AssertionError(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AssertionError(e);
        }
    }

    Response get(String path) {
        return send("GET", path, null);
    }

    Response post(String path, String body) {
        return send("POST", path, body);
    }

    Response put(String path, String body) {
        return send("PUT", path, body);
    }

    Response delete(String path) {
        return send("DELETE", path, null);
    }

    /**
     * A request written by hand on a socket, so that {@code Host} and {@code Origin} can be anything: the JDK's client does
     * not let a program set {@code Host}.
     */
    Response raw(String method, String path, Map<String, String> headers) {
        return raw(method, path, headers, null);
    }

    /** As {@link #raw(String, String, Map)}, with a body whose {@code Content-Length} is set. */
    Response raw(String method, String path, Map<String, String> headers, String body) {
        Map<String, String> all = new LinkedHashMap<>();
        all.put("Host", "127.0.0.1:" + port);
        all.putAll(headers);
        all.put("Connection", "close");
        try (Socket socket = new Socket("127.0.0.1", port)) {
            OutputStream out = socket.getOutputStream();
            StringBuilder request = new StringBuilder(method + " " + path + " HTTP/1.1\r\n");
            all.forEach((name, value) -> {
                if (value != null) {
                    request.append(name).append(": ").append(value).append("\r\n");
                }
            });
            if (body != null) {
                request.append("Content-Length: ").append(body.getBytes(StandardCharsets.UTF_8).length).append("\r\n");
            }
            out.write((request + "\r\n" + (body == null ? "" : body)).getBytes(StandardCharsets.UTF_8));
            out.flush();
            return read(socket.getInputStream());
        } catch (IOException e) {
            throw new AssertionError(e);
        }
    }

    private static Response read(InputStream in) throws IOException {
        BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
        String status = reader.readLine();
        Map<String, List<String>> headers = new LinkedHashMap<>();
        String line;
        while ((line = reader.readLine()) != null && !line.isEmpty()) {
            int colon = line.indexOf(':');
            headers.computeIfAbsent(line.substring(0, colon).trim(), n -> new ArrayList<>())
                    .add(line.substring(colon + 1).trim());
        }
        StringBuilder body = new StringBuilder();
        char[] buffer = new char[4096];
        int read;
        while ((read = reader.read(buffer)) > 0) {
            body.append(buffer, 0, read);
        }
        return new Response(Integer.parseInt(status.split(" ")[1]), headers, body.toString());
    }

    /** A server with a profile in the workspace, and the explorer's view of it. */
    InMemoryFhirServer fhirServer(String id) {
        InMemoryFhirServer server = InMemoryFhirServer.start("4.0.1");
        Response created = post("/api/v1/servers", "{\"id\":\"" + id + "\",\"name\":\"Server " + id + "\",\"baseUrl\":\""
                + server.baseUrl() + "\",\"headers\":{},\"fhirVersion\":\"R4\"}");
        if (created.status() != 201) {
            throw new AssertionError("Could not create the server profile: " + created.body());
        }
        return server;
    }
}
