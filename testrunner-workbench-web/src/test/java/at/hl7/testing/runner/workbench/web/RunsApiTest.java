package at.hl7.testing.runner.workbench.web;

import at.hl7.testing.runner.core.config.RunConfiguration;
import at.hl7.testing.runner.core.config.SuiteConfig;
import at.hl7.testing.runner.testsupport.InMemoryFhirServer;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.bind.PropertySourcesPlaceholdersResolver;
import org.springframework.boot.context.properties.source.ConfigurationPropertySources;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.MutablePropertySources;
import org.springframework.core.env.PropertySource;
import org.springframework.core.io.ByteArrayResource;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The P3 API (ADR-0030, ADR-0031, ADR-0032) end to end on real HTTP: preview, start, follow the events, cancel, read the result, an
 * exchange, the report in its frame policy, the configuration a run ran with – and that this configuration is one the command line
 * binds to the same {@link RunConfiguration}.
 */
class RunsApiTest extends ApiTestBase {

    static final String CONTAINED = """
            {"resourceType":"TestScript","id":"%1$s","url":"http://example.org/TestScript/%1$s","name":"%1$s",
             "status":"draft","contained":[{"resourceType":"Patient","id":"pat","name":[{"family":"Muster"}]}],
             "fixture":[{"id":"patient","autocreate":false,"autodelete":false,"resource":{"reference":"#pat"}}],
             "test":[{"id":"t1","name":"create","action":[
               {"operation":{"type":{"system":"http://terminology.hl7.org/CodeSystem/testscript-operation-codes",
                                     "code":"create"},"resource":"Patient","sourceId":"patient"}},
               {"assert":{"direction":"response","responseCode":"201","warningOnly":false}}]}]}""";

    /** A suite with one TestScript, bound to the server; its folder is below the workspace. */
    String suite(String server, String... testScripts) throws IOException {
        String name = unique("run-suite");
        Response created = post("/api/v1/suites", "{\"name\":\"" + name + "\",\"path\":\"" + name
                + "\",\"fhirVersion\":\"R4\",\"igs\":[],\"server\":\"" + server + "\"}");
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        Path folder = Files.createDirectories(WORKSPACE.resolve(name).resolve("Test_Scripts"));
        for (String testScript : testScripts) {
            Files.writeString(folder.resolve("TestScript-" + testScript + ".json"), CONTAINED.formatted(testScript));
        }
        return name;
    }

    static String start(String suite) {
        return "{\"suites\":[\"" + suite + "\"],\"mode\":\"run\",\"testScripts\":[],\"tests\":[],\"options\":{},\"secrets\":{}}";
    }

    JsonNode await(String id) throws InterruptedException {
        for (int i = 0; i < 3000; i++) {
            JsonNode view = get("/api/v1/runs/" + id).json();
            String state = view.get("state").asText();
            if (!state.equals("running") && !state.equals("stopping")) {
                return view;
            }
            Thread.sleep(10);
        }
        throw new AssertionError("The run did not end");
    }

    Response events(String id) throws IOException, InterruptedException {
        HttpResponse<String> response = client.send(HttpRequest.newBuilder(URI.create(url("/api/v1/runs/" + id + "/events")))
                .header("Cookie", "workbench-token=" + TOKEN).header("Accept", "text/event-stream").build(),
                HttpResponse.BodyHandlers.ofString());
        return new Response(response.statusCode(), response.headers().map(), response.body());
    }

    /** What the page Runs needs to lead from the message to the exchange and to the file, while it runs and read back. */
    @Test
    void aFixtureThatCouldNotBeCreatedNamesItsRequestAndItsFixture() throws Exception {
        String serverId = unique("srv");
        try (InMemoryFhirServer server = fhirServer(serverId)) {
            server.on("POST", "/Patient", InMemoryFhirServer.Answer.json(422, "{\"resourceType\":\"OperationOutcome\"}"));
            String suite = suite(serverId);
            Path folder = WORKSPACE.resolve(suite);
            Files.createDirectories(folder.resolve("Example_Instances"));
            Files.writeString(folder.resolve("Example_Instances/Patient-p1.json"), "{\"resourceType\":\"Patient\",\"id\":\"p1\"}");
            Files.writeString(folder.resolve("Test_Scripts/TestScript-rejected.json"), """
                    {"resourceType":"TestScript","url":"http://example.org/TestScript/rejected","name":"Rejected","status":"draft",
                     "fixture":[{"id":"patient","autocreate":true,"autodelete":true,"resource":{"reference":"Patient/p1"}}],
                     "test":[{"action":[{"operation":{"resource":"Patient","type":{"code":"search"},"encodeRequestUrl":true}}]}]}""");

            String id = post("/api/v1/runs", start(suite)).json().get("id").asText();
            JsonNode testScript = await(id).get("testScripts").get(0);

            JsonNode messages = testScript.get("phases").get(0).get("messages");
            assertThat(messages).as(testScript.toString()).hasSize(1);
            assertThat(messages.get(0).get("fixture").asText()).isEqualTo("patient");
            assertThat(messages.get(0).get("warning").asBoolean()).isFalse();
            String requestId = messages.get(0).get("requestId").asText();
            assertThat(get("/api/v1/runs/" + id + "/exchanges/" + requestId).json().get("response").asText()).contains("422");
            JsonNode fixture = get("/api/v1/suites/" + suite + "/fixtures").json().get(0);
            assertThat(fixture.get("file").asText()).isEqualTo("Patient-p1.json");
            assertThat(fixture.get("usedBy").get(0).get("fixtureId").asText()).isEqualTo("patient");
            assertThat(fixture.get("usedBy").get(0).get("testScript").asText()).isEqualTo(testScript.get("file").asText());
        }
    }

    @Test
    void aRunIsPreviewedStartedFollowedAndReadBackThroughTheApi() throws Exception {
        String serverId = unique("srv");
        try (InMemoryFhirServer server = fhirServer(serverId)) {
            String suite = suite(serverId, "one", "two");

            Response preview = post("/api/v1/runs/preview", start(suite));
            assertThat(preview.status()).as(preview.body()).isEqualTo(200);
            assertThat(preview.json().get("ready").asBoolean()).isTrue();
            assertThat(preview.json().get("testScripts")).extracting(t -> t.get("file").asText())
                    .containsExactly("TestScript-one.json", "TestScript-two.json");
            assertThat(preview.json().get("effectiveConfig").asText()).contains("base-url: \"" + server.baseUrl() + "\"");
            assertThat(server.requests()).as("a preview sends nothing").isEmpty();

            Response started = post("/api/v1/runs", start(suite));
            assertThat(started.status()).as(started.body()).isEqualTo(202);
            String id = started.json().get("id").asText();
            assertThat(started.header("Location")).isEqualTo("/api/v1/runs/" + id);
            assertThat(id).startsWith("run_");

            Response events = events(id);
            assertThat(events.status()).isEqualTo(200);
            assertThat(events.header("Content-Type")).startsWith("text/event-stream");
            assertThat(events.body()).contains("event:run-started", "event:testscript-started", "event:action-finished",
                    "event:testscript-finished", "event:run-finished", "id:1");
            assertThat(events.body()).as("only what openapi.yaml describes").doesNotContain("\"last\"", "endsStream");

            JsonNode run = await(id);
            assertThat(run.get("state").asText()).isEqualTo("finished");
            assertThat(run.get("outcome").asText()).isEqualTo("pass");
            assertThat(run.get("counts").get("pass").asInt()).isEqualTo(2);
            assertThat(run.get("testScripts")).hasSize(2).allSatisfy(t -> assertThat(t.get("outcome").asText()).isEqualTo("pass"));
            assertThat(run.get("report").asBoolean()).isTrue();
            assertThat(run.get("effectiveConfig").asBoolean()).isTrue();
            assertThat(run.get("log").asBoolean()).as("the application's run listener writes testrunner.log").isTrue();
            assertThat(get("/api/v1/runs").json()).anyMatch(r -> r.get("id").asText().equals(id)
                    && r.get("state").asText().equals("finished"));

            JsonNode action = run.get("testScripts").get(0).get("phases").findValues("requestId").getFirst();
            Response exchange = get("/api/v1/runs/" + id + "/exchanges/" + action.asText());
            assertThat(exchange.status()).isEqualTo(200);
            assertThat(exchange.json().get("request").asText()).startsWith("POST ");
            assertThat(exchange.json().get("response").asText()).contains("201");

            Response log = get("/api/v1/runs/" + id + "/log");
            assertThat(log.status()).isEqualTo(200);
            assertThat(log.header("Content-Type")).startsWith("text/plain");
            assertThat(log.body()).contains("FHIR TestScript Runner - " + id);
            Response effective = get("/api/v1/runs/" + id + "/effective-config");
            assertThat(effective.header("Content-Type")).startsWith("text/plain");
            assertThat(effective.body()).startsWith("# Written by the workbench");
        }
    }

    @Test
    @SuppressWarnings("try")
    void theReportIsAPageWithoutScriptThatOnlyThisApplicationMayFrame() throws Exception {
        String serverId = unique("srv");
        try (InMemoryFhirServer ignored = fhirServer(serverId)) {
            String id = post("/api/v1/runs", start(suite(serverId, "one"))).json().get("id").asText();
            await(id);

            Response report = get("/api/v1/runs/" + id + "/report");

            assertThat(report.status()).isEqualTo(200);
            assertThat(report.header("Content-Type")).startsWith("text/html");
            assertThat(report.body()).contains("<html").contains("Content-Security-Policy");
            assertThat(report.headers().get("Content-Security-Policy")).as("one policy, not two").hasSize(1);
            assertThat(report.header("Content-Security-Policy")).isEqualTo("default-src 'none'; style-src 'unsafe-inline';"
                    + " frame-ancestors 'self'; base-uri 'none'");
            assertThat(report.header("X-Frame-Options")).isEqualTo("SAMEORIGIN");
            assertThat(report.header("X-Content-Type-Options")).isEqualTo("nosniff");
            assertThat(get("/api/v1/runs/" + id).header("X-Frame-Options")).as("the API's other answers cannot be framed")
                    .isEqualTo("DENY");
            assertThat(get("/api/v1/runs/" + id).header("Content-Security-Policy")).contains("frame-ancestors 'none'");
        }
    }

    @Test
    void theConfigurationARunRanWithIsOneTheCommandLineBindsToTheSame() throws Exception {
        String serverId = unique("srv");
        try (InMemoryFhirServer server = InMemoryFhirServer.start("4.0.1")) {
            assertThat(post("/api/v1/servers", "{\"id\":\"" + serverId + "\",\"name\":\"S\",\"baseUrl\":\"" + server.baseUrl()
                    + "\",\"headers\":{\"Authorization\":\"Bearer ${API_TOKEN}\"},\"fhirVersion\":\"R4\"}").status()).isEqualTo(201);
            String suite = suite(serverId, "one", "two");
            String body = "{\"suites\":[\"" + suite + "\"],\"mode\":\"run\",\"testScripts\":[\"*one*\"],\"tests\":[],"
                    + "\"options\":{\"parallelism\":2,\"timeoutSeconds\":600,\"failFast\":true,\"validateTestScripts\":false},"
                    + "\"secrets\":{\"API_TOKEN\":\"given-for-this-run\"}}";

            Response started = post("/api/v1/runs", body);
            assertThat(started.status()).as(started.body()).isEqualTo(202);
            String id = started.json().get("id").asText();
            assertThat(await(id).get("outcome").asText()).isEqualTo("pass");
            String text = get("/api/v1/runs/" + id + "/effective-config").body();

            assertThat(text).contains("Bearer ${API_TOKEN}").doesNotContain("given-for-this-run");
            assertThat(started.body() + get("/api/v1/runs/" + id).body() + get("/api/v1/runs/" + id + "/log").body()
                    + get("/api/v1/runs/" + id + "/report").body()).doesNotContain("given-for-this-run");
            RunConfiguration bound = bind(text, Map.of("API_TOKEN", "from-the-command-line"));
            assertThat(bound.problems()).as("the command line accepts the file").isEmpty();
            assertThat(bound.fhirServer().base()).contains(server.baseUrl());
            assertThat(bound.fhirServer().headers()).containsEntry("Authorization", "Bearer from-the-command-line");
            assertThat(bound.suites()).singleElement().satisfies(s -> {
                assertThat(s.name()).isEqualTo(suite);
                assertThat(s.fhirVersion()).isEqualTo("R4");
                assertThat(s.baseDir()).isEqualTo(WORKSPACE.toRealPath().resolve(suite));
                assertThat(s.resolvedTestScriptsDir()).isDirectory();
            });
            assertThat(bound.execution().parallelism()).isEqualTo(2);
            assertThat(bound.execution().timeout()).isEqualTo(Duration.ofSeconds(600));
            assertThat(bound.execution().failFast()).isTrue();
            assertThat(bound.validation().validateTestScripts()).isFalse();
            assertThat(bound.select().testScripts()).containsExactly("*one*");
            assertThat(bound.reporting().outputDir()).isEqualTo(WORKSPACE.toRealPath().resolve("runs"));
            assertThat(bound.reporting().formats()).containsExactly("junit", "summary", "json", "testreport", "html");
            assertThat(bound.suites().stream().map(SuiteConfig::name)).containsExactly(suite);
        }
    }

    /** A TestScript for two servers (ADR-0019): it asks the destinations 1 and 2 for their CapabilityStatement. */
    static final String TWO_SERVERS = """
            {"resourceType":"TestScript","id":"two","url":"http://example.org/TestScript/two","name":"two","status":"draft",
             "destination":[{"index":1,"profile":{"system":"http://terminology.hl7.org/CodeSystem/testscript-profile-destination-types",
                                                  "code":"FHIR-Server"}},
                            {"index":2,"profile":{"system":"http://terminology.hl7.org/CodeSystem/testscript-profile-destination-types",
                                                  "code":"FHIR-Server"}}],
             "test":[{"id":"t1","name":"both","action":[
               {"operation":{"type":{"system":"http://terminology.hl7.org/CodeSystem/testscript-operation-codes",
                                     "code":"capabilities"},"destination":1}},
               {"assert":{"direction":"response","responseCode":"200","warningOnly":false}},
               {"operation":{"type":{"system":"http://terminology.hl7.org/CodeSystem/testscript-operation-codes",
                                     "code":"capabilities"},"destination":2}},
               {"assert":{"direction":"response","responseCode":"200","warningOnly":false}}]}]}""";

    @Test
    void aSuiteMapsTheDestinationsOfATestScriptToServersARunUsesThemAndTheConfigurationBindsBack() throws Exception {
        String first = unique("srv");
        String second = unique("srv");
        try (InMemoryFhirServer one = fhirServer(first); InMemoryFhirServer two = fhirServer(second)) {
            String name = unique("two-servers");
            Response created = post("/api/v1/suites", "{\"name\":\"" + name + "\",\"path\":\"" + name
                    + "\",\"fhirVersion\":\"R4\",\"igs\":[],\"fhirServers\":{\"1\":\"" + first + "\",\"2\":\"" + second
                    + "\"}}");
            assertThat(created.status()).as(created.body()).isEqualTo(201);
            assertThat(created.json().get("fhirServers").get("2").asText()).isEqualTo(second);
            Files.writeString(Files.createDirectories(WORKSPACE.resolve(name).resolve("Test_Scripts"))
                    .resolve("TestScript-two.json"), TWO_SERVERS);
            assertThat(get("/api/v1/suites/" + name + "/testscripts").json().get(0).get("destinations"))
                    .extracting(JsonNode::asInt).containsExactly(1, 2);

            Response preview = post("/api/v1/runs/preview", start(name));
            assertThat(preview.json().get("problems")).as(preview.body()).isEmpty();
            assertThat(preview.json().get("suites").get(0).get("destinations")).extracting(d -> d.get("server").asText())
                    .containsExactly(first, second);
            assertThat(preview.json().get("testScripts").get(0).get("destinations")).extracting(JsonNode::asInt)
                    .containsExactly(1, 2);

            String id = post("/api/v1/runs", start(name)).json().get("id").asText();
            assertThat(await(id).get("outcome").asText()).isEqualTo("pass");
            assertThat(one.requestLines()).containsExactly("GET /metadata");
            assertThat(two.requestLines()).containsExactly("GET /metadata");

            RunConfiguration bound = bind(get("/api/v1/runs/" + id + "/effective-config").body(), Map.of());
            assertThat(bound.problems()).as("the command line accepts the file").isEmpty();
            assertThat(bound.suites().getFirst().fhirServers()).containsOnlyKeys(1, 2);
            assertThat(bound.suites().getFirst().fhirServers().get(1).base()).contains(one.baseUrl());
            assertThat(bound.suites().getFirst().fhirServers().get(2).base()).contains(two.baseUrl());
        }
    }

    static RunConfiguration bind(String yaml, Map<String, Object> environment) throws IOException {
        List<PropertySource<?>> loaded = new YamlPropertySourceLoader().load("effective-config",
                new ByteArrayResource(yaml.getBytes(StandardCharsets.UTF_8)));
        MutablePropertySources sources = new MutablePropertySources();
        loaded.forEach(sources::addLast);
        sources.addLast(new MapPropertySource("environment", environment));
        Binder binder = new Binder(ConfigurationPropertySources.from(sources), new PropertySourcesPlaceholdersResolver(sources));
        return binder.bind("testrunner", RunConfiguration.class).get();
    }

    @Test
    void aSecondRunIsRefusedWith409AndCancelEndsTheFirstAsStopped() throws Exception {
        String serverId = unique("srv");
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        try (InMemoryFhirServer server = fhirServer(serverId)) {
            server.beforeAnswer(request -> {
                entered.countDown();
                try {
                    release.await(30, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            });
            String suite = suite(serverId, "one", "two");
            String id = post("/api/v1/runs", start(suite)).json().get("id").asText();
            try {
                assertThat(entered.await(30, TimeUnit.SECONDS)).isTrue();

                Response second = post("/api/v1/runs", start(suite));
                assertThat(second.status()).isEqualTo(409);
                assertThat(second.json().get("type").asText()).isEqualTo("urn:testrunner:problem:run-active");
                assertThat(second.json().get("detail").asText()).contains(id);
                JsonNode running = get("/api/v1/runs/" + id).json();
                assertThat(running.get("state").asText()).isEqualTo("running");
                assertThat(running.has("outcome")).isFalse();

                Response cancelled = post("/api/v1/runs/" + id + "/cancel", "");
                assertThat(cancelled.status()).isEqualTo(200);
                assertThat(cancelled.json().get("state").asText()).isEqualTo("stopping");
            } finally {
                release.countDown();
            }

            Response events = events(id);
            assertThat(events.body()).contains("event:run-stopped").doesNotContain("event:run-finished");
            JsonNode stopped = await(id);
            assertThat(stopped.get("state").asText()).isEqualTo("stopped");
            assertThat(stopped.get("outcome").asText()).isEqualTo("error");
            assertThat(stopped.get("report").asBoolean()).isTrue();
        }
    }

    @Test
    void whatIsWrongIsAProblemDetailWithItsOwnType() {
        Response unknownSuite = post("/api/v1/runs", start("no-such-suite"));
        assertThat(unknownSuite.status()).isEqualTo(400);
        assertThat(unknownSuite.json().get("type").asText()).isEqualTo("urn:testrunner:problem:validation");
        assertThat(unknownSuite.json().get("problems")).extracting(JsonNode::asText)
                .containsExactly("There is no suite 'no-such-suite'");
        Response preview = post("/api/v1/runs/preview", "{\"suites\":[],\"mode\":\"run\",\"testScripts\":[],\"tests\":[],"
                + "\"options\":{},\"secrets\":{}}");
        assertThat(preview.status()).as("a preview says what is wrong in its body").isEqualTo(200);
        assertThat(preview.json().get("ready").asBoolean()).isFalse();

        for (String path : List.of("/api/v1/runs/run_2020-01-01_00-00-00-000", "/api/v1/runs/nope",
                "/api/v1/runs/run_2020-01-01_00-00-00-000/report", "/api/v1/runs/run_2020-01-01_00-00-00-000/events",
                "/api/v1/runs/run_2020-01-01_00-00-00-000/effective-config", "/api/v1/runs/%2e%2e/report",
                "/api/v1/runs/run_2020-01-01_00-00-00-000/exchanges/REQ-0001")) {
            Response response = get(path);
            assertThat(response.status()).as(path).isEqualTo(404);
            assertThat(response.json().get("type").asText()).as(path).isEqualTo("urn:testrunner:problem:not-found");
        }
        assertThat(post("/api/v1/runs/nope/cancel", "").status()).isEqualTo(404);
        assertThat(post("/api/v1/runs", "{not json").status()).isEqualTo(400);
    }

    @Test
    void aRunOfTheCommandLineIsInTheHistoryAndCanBeRead() throws IOException {
        Path folder = Files.createDirectories(WORKSPACE.resolve("runs").resolve("run_2019-05-06_07-08-09-010"));
        Files.writeString(folder.resolve("result.json"), """
                {"runId":"run_2019-05-06_07-08-09-010","started":"2019-05-06T05:08:09.010Z","durationMs":900,"outcome":"PASS",
                 "testScripts":[{"index":1,"suite":"cli","name":"X","url":"http://example.org/x","source":"/tmp/x/TestScript-x.json",
                  "fhirVersion":"R4","outcome":"PASS","durationMs":800,"fhirServers":["http://example.org/fhir"],"phases":[]}]}""");

        assertThat(get("/api/v1/runs").json()).anyMatch(r -> r.get("id").asText().equals("run_2019-05-06_07-08-09-010")
                && r.get("state").asText().equals("finished") && r.get("outcome").asText().equals("pass"));
        JsonNode run = get("/api/v1/runs/run_2019-05-06_07-08-09-010").json();
        assertThat(run.get("testScripts").get(0).get("file").asText()).isEqualTo("TestScript-x.json");
        assertThat(run.get("servers")).extracting(JsonNode::asText).containsExactly("http://example.org/fhir");
        assertThat(run.get("report").asBoolean()).isFalse();
    }
}
