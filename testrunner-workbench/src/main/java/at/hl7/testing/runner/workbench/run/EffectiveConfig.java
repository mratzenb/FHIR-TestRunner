package at.hl7.testing.runner.workbench.run;

import at.hl7.testing.runner.core.config.AttachConfig;
import at.hl7.testing.runner.core.config.FhirServerConfig;
import at.hl7.testing.runner.core.config.OAuth2Config;
import at.hl7.testing.runner.core.config.RunConfiguration;
import at.hl7.testing.runner.core.config.SuiteConfig;
import at.hl7.testing.runner.core.config.ValidationConfig;
import at.hl7.testing.runner.core.config.ValidatorMode;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * The configuration a run ran with, as {@code effective-config.yml} (ADR-0032): the {@code testrunner.*} tree of a
 * {@link RunConfiguration}, so that <em>any</em> run of the workbench can be repeated by
 * {@code java -jar testrunner-app.jar --config=run_…/effective-config.yml} and the file, not the UI, is the reproducible record.
 *
 * <p>It is rendered from a configuration that was built with every environment variable left as the reference
 * {@code ${NAME}}, never from the one that ran, so a credential cannot get into it by a slip of this class. The IGs of a suite are
 * written with the version found ({@code 2.1.x} became {@code 2.1.3}) and a comment says what they were resolved from, so the file
 * explains the run after the registry has moved on (ADR-0018, ADR-0036).
 */
final class EffectiveConfig {

    private EffectiveConfig() {
    }

    /**
     * @param shown    the configuration with references instead of credentials
     * @param check    whether it is for a check: nothing is sent, so the repeat is {@code --check}
     * @param igNotes  for each suite name, one comment per IG source, in the order of {@code suites[n].igs}: what it was asked as
     * @param notes    lines for the head of the file: what else the run had that one configuration cannot say (more validators)
     */
    static String render(RunConfiguration shown, boolean check, Map<String, List<String>> igNotes, List<String> notes) {
        Map<String, Object> root = new LinkedHashMap<>();
        AtomicInteger comments = new AtomicInteger();
        root.put("#" + comments.incrementAndGet(), new Yaml.Comment("Written by the workbench: the configuration this run ran with."
                + "\nRepeat it from a command line with the same environment variables:"
                + "\n  java -jar testrunner-app.jar --config=effective-config.yml" + (check ? " --check" : "")
                + "\nCredentials are references (${NAME}), never values."));
        for (String note : notes) {
            root.put("#" + comments.incrementAndGet(), new Yaml.Comment(note));
        }
        Map<String, Object> testrunner = new LinkedHashMap<>();
        Map<String, Object> runServer = server(shown.fhirServer());
        // no server for the whole run – the suites of a run that go to different servers have one each – is no entry at all
        if (!check && !runServer.isEmpty()) {
            testrunner.put("fhir-server", runServer);
        }
        testrunner.put("suites", suites(shown, check, igNotes, comments));
        testrunner.put("http", http(shown));
        testrunner.put("execution", execution(shown));
        testrunner.put("validation", validation(shown.validation()));
        testrunner.put("reporting", reporting(shown));
        if (!shown.select().selectsAll()) {
            Map<String, Object> select = new LinkedHashMap<>();
            select.put("test-scripts", shown.select().testScripts().isEmpty() ? null : shown.select().testScripts());
            select.put("tests", shown.select().tests().isEmpty() ? null : shown.select().tests());
            testrunner.put("select", select);
        }
        Map<String, Object> packages = new LinkedHashMap<>();
        packages.put("cache-dir", shown.packages().cacheDir().toString());
        packages.put("registry", shown.packages().registry().toString());
        packages.put("ci-build", shown.packages().ciBuild().toString());
        testrunner.put("packages", packages);
        root.put("testrunner", testrunner);
        return Yaml.write(root);
    }

    private static Map<String, Object> server(FhirServerConfig server) {
        Map<String, Object> map = new LinkedHashMap<>();
        server.base().ifPresent(base -> map.put("base-url", base));
        if (!server.headers().isEmpty()) {
            map.put("headers", new LinkedHashMap<String, Object>(server.headers()));
        }
        OAuth2Config oauth2 = server.oauth2();
        if (oauth2 != null) {
            Map<String, Object> auth = new LinkedHashMap<>();
            auth.put("token-url", oauth2.tokenUrl() == null ? null : oauth2.tokenUrl().toString());
            auth.put("client-id", oauth2.clientId());
            auth.put("client-secret", oauth2.clientSecret());
            auth.put("scope", oauth2.scope());
            auth.put("client-authentication", oauth2.clientAuthentication().name().toLowerCase(Locale.ROOT));
            map.put("oauth2", auth);
        }
        return map;
    }

    private static List<Object> suites(RunConfiguration shown, boolean check, Map<String, List<String>> igNotes,
                                       AtomicInteger comments) {
        List<Object> suites = new ArrayList<>();
        for (SuiteConfig suite : shown.suites()) {
            Map<String, Object> map = new LinkedHashMap<>();
            map.put("name", suite.name());
            map.put("base-dir", suite.baseDir() == null ? null : suite.baseDir().toString());
            map.put("fhir-version", suite.fhirVersion());
            if (!suite.igs().isEmpty()) {
                List<Object> igs = new ArrayList<>();
                List<String> notes = igNotes.getOrDefault(suite.name(), List.of());
                for (int i = 0; i < suite.igs().size(); i++) {
                    if (i < notes.size() && notes.get(i) != null) {
                        igs.add(new Yaml.Comment(notes.get(i)));
                    }
                    igs.add(suite.igs().get(i));
                }
                map.put("igs", igs);
            }
            if (!check && suite.fhirServer() != null) {
                map.put("fhir-server", server(suite.fhirServer()));
            }
            if (!check && !suite.fhirServers().isEmpty()) {
                Map<String, Object> destinations = new LinkedHashMap<>();
                suite.fhirServers().forEach((index, destination) -> destinations.put(String.valueOf(index), server(destination)));
                map.put("fhir-servers", destinations);
            }
            suites.add(map);
        }
        return suites;
    }

    private static Map<String, Object> http(RunConfiguration shown) {
        Map<String, Object> http = new LinkedHashMap<>();
        http.put("connect-timeout", duration(shown.http().connectTimeout()));
        http.put("request-timeout", duration(shown.http().requestTimeout()));
        http.put("follow-redirects", shown.http().followRedirects());
        return http;
    }

    private static Map<String, Object> execution(RunConfiguration shown) {
        Map<String, Object> execution = new LinkedHashMap<>();
        execution.put("parallelism", shown.execution().parallelism());
        execution.put("rewrite-references", shown.execution().rewriteReferences().name().toLowerCase(Locale.ROOT));
        execution.put("timeout", shown.execution().timeout() == null ? null : duration(shown.execution().timeout()));
        execution.put("test-script-timeout", shown.execution().testScriptTimeout() == null ? null
                : duration(shown.execution().testScriptTimeout()));
        execution.put("fail-fast", shown.execution().failFast());
        return execution;
    }

    private static Map<String, Object> validation(ValidationConfig validation) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("enabled", validation.enabled());
        if (!validation.enabled()) {
            map.put("validate-test-scripts", false);
            return map;
        }
        map.put("mode", validation.mode().name().toLowerCase(Locale.ROOT));
        if (validation.mode() != ValidatorMode.ATTACH) {
            map.put("validator-jar", validation.validatorJar() == null ? null : validation.validatorJar().toString());
            map.put("java-executable", validation.javaExecutable() == null ? null
                    : validation.javaExecutable().toString());
            map.put("jvm-arguments", validation.jvmArguments().isEmpty() ? null : validation.jvmArguments());
            map.put("terminology-server", validation.terminologyServer());
            map.put("locale", validation.locale());
        }
        map.put("timeout", duration(validation.timeout()));
        map.put("validate-test-scripts", validation.validateTestScripts());
        map.put("extra-arguments", validation.extraArguments().isEmpty() ? null : validation.extraArguments());
        if (validation.mode() == ValidatorMode.ATTACH) {
            AttachConfig attach = validation.attach();
            Map<String, Object> attached = new LinkedHashMap<>();
            attached.put("url", attach.url() == null ? null : attach.url().toString());
            attached.put("fhir-version", attach.fhirVersion());
            attached.put("igs", attach.igs().isEmpty() ? null : attach.igs());
            attached.put("allow-remote", attach.allowRemote());
            map.put("attach", attached);
        }
        return map;
    }

    private static Map<String, Object> reporting(RunConfiguration shown) {
        Map<String, Object> reporting = new LinkedHashMap<>();
        reporting.put("output-dir", shown.reporting().outputDir().toString());
        reporting.put("formats", shown.reporting().formats());
        reporting.put("communication-log", shown.reporting().communicationLog());
        reporting.put("redact-headers", shown.reporting().redactHeaders());
        reporting.put("log-file", shown.reporting().logFile());
        reporting.put("log-file-level", shown.reporting().logFileLevel());
        return reporting;
    }

    /** As the configuration writes it, {@code 10s} or {@code 250ms}. */
    static String duration(Duration duration) {
        long millis = duration.toMillis();
        return millis % 1000 == 0 ? millis / 1000 + "s" : millis + "ms";
    }
}
