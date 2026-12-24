package at.hl7.testing.runner.workbench.server;

import at.hl7.testing.runner.core.http.FhirResponse;
import at.hl7.testing.runner.core.model.ContentFormat;
import at.hl7.testing.runner.core.model.FhirVersion;
import at.hl7.testing.runner.core.model.HttpMethod;
import at.hl7.testing.runner.workbench.common.Identifiers;
import at.hl7.testing.runner.workbench.common.References;
import at.hl7.testing.runner.workbench.common.WorkbenchException;
import at.hl7.testing.runner.workbench.ig.IgEntries;
import at.hl7.testing.runner.workbench.ig.IgProfileView;
import at.hl7.testing.runner.workbench.ig.IgView;
import at.hl7.testing.runner.workbench.suite.SuiteIg;
import at.hl7.testing.runner.workbench.suite.SuiteIgs;
import at.hl7.testing.runner.workbench.suite.SuiteView;
import at.hl7.testing.runner.workbench.suite.Suites;
import at.hl7.testing.runner.workbench.workspace.LastCheck;
import at.hl7.testing.runner.workbench.workspace.OAuth2Profile;
import at.hl7.testing.runner.workbench.workspace.Section;
import at.hl7.testing.runner.workbench.workspace.ServerProfile;
import at.hl7.testing.runner.workbench.workspace.Suite;
import at.hl7.testing.runner.workbench.workspace.WorkbenchStore;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.Nonnull;

import java.net.URI;
import java.time.Clock;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * The servers to explore and test against: profiles of the workspace with a name, a FHIR version and credentials as
 * references (ADR-0032), and <em>Check</em>, which reads the server's CapabilityStatement and sets what it declares
 * against the IGs of the suites that use it (ADR-0036).
 */
public final class ServerProfiles {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Set<String> OAUTH_AUTHENTICATION = Set.of("BASIC", "POST");

    private final WorkbenchStore store;
    private final ServerConnection connection;
    private final Suites suites;
    private final IgEntries igEntries;
    private final Clock clock;

    public ServerProfiles(@Nonnull WorkbenchStore store, @Nonnull ServerConnection connection, @Nonnull Suites suites,
                          @Nonnull IgEntries igEntries, @Nonnull Clock clock) {
        this.store = store;
        this.connection = connection;
        this.suites = suites;
        this.igEntries = igEntries;
        this.clock = clock;
    }

    @Nonnull
    public List<ServerProfile> list() {
        return store.list(Section.SERVERS);
    }

    /** @throws WorkbenchException {@code not-found} */
    @Nonnull
    public ServerProfile get(@Nonnull String id) {
        return list().stream().filter(s -> s.id().equals(id)).findFirst()
                .orElseThrow(() -> WorkbenchException.notFound("server", id));
    }

    /**
     * Adds a server. One without an id gets one made from its name; {@code lastCheck} is the workbench's and ignored.
     *
     * @throws WorkbenchException {@code validation} for a profile that is not acceptable, {@code conflict} if the id
     *                            exists
     */
    @Nonnull
    public ServerProfile create(@Nonnull ServerProfile profile) {
        return store.update(document -> {
            List<ServerProfile> servers = document.list(Section.SERVERS);
            String id = profile.id() == null || profile.id().isBlank()
                    ? Identifiers.unique(Identifiers.slug(profile.name() == null ? "" : profile.name()),
                    servers.stream().map(ServerProfile::id).toList())
                    : profile.id().trim();
            ServerProfile normalized = normalize(profile.withId(id).withLastCheck(null));
            if (servers.stream().anyMatch(s -> s.id().equals(id))) {
                throw WorkbenchException.conflict("There is a server '" + id + "' already");
            }
            servers.add(normalized);
            document.set(Section.SERVERS, servers);
            return normalized;
        });
    }

    /** Replaces the profile {@code id}; the id cannot change, the last check is kept. */
    @Nonnull
    public ServerProfile update(@Nonnull String id, @Nonnull ServerProfile profile) {
        if (profile.id() != null && !profile.id().isBlank() && !profile.id().equals(id)) {
            throw WorkbenchException.invalid("The id of a server cannot change ('" + id + "' to '" + profile.id()
                    + "'): add a new server instead");
        }
        return store.update(document -> {
            List<ServerProfile> servers = document.list(Section.SERVERS);
            int index = indexOf(servers, id);
            ServerProfile normalized = normalize(profile.withId(id).withLastCheck(servers.get(index).lastCheck()));
            servers.set(index, normalized);
            document.set(Section.SERVERS, servers);
            return normalized;
        });
    }

    /** @throws WorkbenchException {@code conflict} while a suite uses the server */
    public void delete(@Nonnull String id) {
        store.update(document -> {
            List<ServerProfile> servers = document.list(Section.SERVERS);
            int index = indexOf(servers, id);
            List<String> users = document.list(Section.SUITES).stream()
                    .filter(s -> id.equals(s.server()) || s.fhirServers().containsValue(id)).map(Suite::name).toList();
            if (!users.isEmpty()) {
                throw WorkbenchException.conflict("The server '" + id + "' is used by the suite"
                        + (users.size() > 1 ? "s " : " ") + String.join(", ", users) + "; change the suite first");
            }
            servers.remove(index);
            document.set(Section.SERVERS, servers);
            return null;
        });
    }

    /**
     * Reads the CapabilityStatement of the server and compares it with the IGs of the suites that use it. The result is
     * kept as the profile's last check, and the FHIR version it found is the profile's if it had none.
     *
     * @throws WorkbenchException {@code server-unreachable} if the server gave no response
     */
    @Nonnull
    public ServerCheck check(@Nonnull String id) {
        ServerProfile profile = get(id);
        ServerConnection.Sent sent;
        try {
            sent = connection.send(profile, HttpMethod.GET, "metadata", Map.of("Accept", "application/fhir+json"), null);
        } catch (WorkbenchException e) {
            if (e.kind() == WorkbenchException.Kind.SERVER_UNREACHABLE) {
                remember(id, new LastCheck(clock.instant().toString(), false, null, e.getMessage()), null);
            }
            throw e;
        }
        FhirResponse response = sent.exchange().response();
        List<String> problems = new ArrayList<>();
        JsonNode statement = statement(response, problems);
        String reported = statement == null ? null : text(statement.get("fhirVersion"));
        String detected = detect(reported);
        List<String> warnings = new ArrayList<>();
        if (reported != null && detected == null) {
            warnings.add("The server reports FHIR " + reported + ", which no module of this workbench knows");
        }
        if (detected != null && profile.fhirVersion() != null && !profile.fhirVersion().equals(detected)) {
            warnings.add("The profile says FHIR " + profile.fhirVersion() + ", the server reports " + detected);
        }
        List<String> resourceTypes = new ArrayList<>();
        Set<String> declared = new TreeSet<>();
        List<String> guides = new ArrayList<>();
        String software = null;
        if (statement != null) {
            software = software(statement);
            collect(statement, resourceTypes, declared, guides);
        }
        List<ServerCheck.SuiteComparison> comparisons = new ArrayList<>();
        for (SuiteView suite : suites.usingServer(id)) {
            String pin = suite.fhirVersion();
            if (detected != null && !Suite.AUTO.equalsIgnoreCase(pin) && !pin.equalsIgnoreCase(detected)) {
                warnings.add("The suite " + suite.name() + " is FHIR " + pin + ", the server speaks " + detected);
            }
            if (statement != null && !suite.igs().isEmpty()) {
                comparisons.add(compare(suite, declared));
            }
        }
        String checkedAt = clock.instant().toString();
        ServerCheck result = new ServerCheck(id, response.status(), detected, reported, software, resourceTypes,
                List.copyOf(declared), guides, comparisons, warnings, problems, sent.exchange().requestId(), checkedAt);
        remember(id, new LastCheck(checkedAt, true, detected, problems.isEmpty()
                ? summary(detected, software, resourceTypes.size(), declared.size())
                : problems.getFirst()), detected);
        return result;
    }

    private ServerCheck.SuiteComparison compare(SuiteView suite, Set<String> declared) {
        SuiteIgs igs = suites.igs(suite.name());
        Set<String> defined = new LinkedHashSet<>();
        Set<String> all = new LinkedHashSet<>();
        List<String> problems = new ArrayList<>();
        for (SuiteIg ig : igs.igs()) {
            if (ig.check() == null || !ig.check().resolved()) {
                problems.add("The IG " + ig.id() + " cannot be resolved, so it is not compared");
                continue;
            }
            IgView view = igEntries.resolve(ig.id());
            for (IgProfileView profile : view.profiles()) {
                all.add(profile.url());
                if ("resource".equals(profile.kind()) && "constraint".equals(profile.derivation())) {
                    defined.add(profile.url());
                }
            }
        }
        List<String> declaredNoIg = declared.stream().filter(url -> !all.contains(url)).toList();
        List<String> igNotDeclared = defined.stream().filter(url -> !declared.contains(url)).toList();
        return new ServerCheck.SuiteComparison(suite.name(), suite.fhirVersion(), suite.igs(), declaredNoIg,
                igNotDeclared, problems);
    }

    private static JsonNode statement(FhirResponse response, List<String> problems) {
        if (!response.isSuccessful()) {
            problems.add("The server answered " + response.status() + (response.reason().isEmpty() ? "" : " "
                    + response.reason()) + "; a FHIR server answers GET [base]/metadata with its CapabilityStatement");
            return null;
        }
        if (response.body().format() != ContentFormat.JSON) {
            problems.add("The answer is not FHIR JSON (Content-Type " + (response.contentType().isEmpty() ? "none"
                    : response.contentType()) + ") although JSON was asked for");
            return null;
        }
        try {
            JsonNode node = JSON.readTree(response.bodyText());
            if (node == null || !"CapabilityStatement".equals(text(node.get("resourceType")))) {
                problems.add("The answer is " + (node == null ? "empty" : "a " + text(node.get("resourceType")))
                        + ", not a CapabilityStatement");
                return null;
            }
            return node;
        } catch (JsonProcessingException e) {
            problems.add("The answer is no valid JSON: " + e.getOriginalMessage());
            return null;
        }
    }

    private static void collect(JsonNode statement, List<String> types, Set<String> profiles, List<String> guides) {
        for (JsonNode rest : statement.path("rest")) {
            for (JsonNode resource : rest.path("resource")) {
                String type = text(resource.get("type"));
                if (type != null && !types.contains(type)) {
                    types.add(type);
                }
                String profile = text(resource.get("profile"));
                if (profile != null) {
                    profiles.add(profile);
                }
                for (JsonNode supported : resource.path("supportedProfile")) {
                    String url = text(supported);
                    if (url != null) {
                        profiles.add(url);
                    }
                }
            }
        }
        for (JsonNode guide : statement.path("implementationGuide")) {
            String url = text(guide);
            if (url != null) {
                guides.add(url);
            }
        }
    }

    private static String software(JsonNode statement) {
        String name = text(statement.path("software").get("name"));
        String version = text(statement.path("software").get("version"));
        if (name == null) {
            return null;
        }
        return version == null ? name : name + " " + version;
    }

    private static String detect(String reported) {
        if (reported == null) {
            return null;
        }
        try {
            return FhirVersion.parse(reported).name();
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static String summary(String version, String software, int types, int profiles) {
        return (version == null ? "FHIR version unknown" : version) + (software == null ? "" : ", " + software) + ", "
                + types + " resource types, " + profiles + " declared profiles";
    }

    private void remember(String id, LastCheck check, String detected) {
        store.update(document -> {
            List<ServerProfile> servers = document.list(Section.SERVERS);
            for (int i = 0; i < servers.size(); i++) {
                if (servers.get(i).id().equals(id)) {
                    ServerProfile profile = servers.get(i).withLastCheck(check);
                    servers.set(i, profile.fhirVersion() == null && detected != null ? profile.withFhirVersion(detected)
                            : profile);
                    document.set(Section.SERVERS, servers);
                }
            }
            return null;
        });
    }

    private ServerProfile normalize(ServerProfile profile) {
        List<String> problems = new ArrayList<>();
        if (profile.id() == null || !Identifiers.isValid(profile.id())) {
            problems.add("The id must be letters, digits, '.', '_' and '-' (at most 64 characters)");
        }
        if (profile.name() == null || profile.name().isBlank()) {
            problems.add("The name is required");
        }
        problems.addAll(urlProblems("The base URL", profile.baseUrl()));
        String version = profile.fhirVersion();
        if (version != null) {
            try {
                version = FhirVersion.parse(version).name();
            } catch (IllegalArgumentException e) {
                problems.add(e.getMessage());
            }
        }
        Map<String, String> headers = new LinkedHashMap<>();
        profile.headers().forEach((name, value) -> {
            if (name.isBlank() || !name.matches("[!#$%&'*+.^_`|~0-9A-Za-z-]+")) {
                problems.add("'" + name + "' is no header name");
            } else if (value.chars().anyMatch(c -> c < ' ' && c != '\t' || c == 0x7f)) {
                problems.add("The value of the header " + name + " has a control character");
            } else if (isSecret(name) && !References.isCredential(value)) {
                problems.add("The header " + name + " carries credentials, so its value is a reference to an environment"
                        + " variable, e.g. ${FHIR_TOKEN} or Bearer ${FHIR_TOKEN}, never the credential itself: nothing"
                        + " secret is written to the workspace");
            } else {
                headers.put(name, value);
            }
        });
        OAuth2Profile oauth2 = profile.oauth2();
        if (oauth2 != null) {
            problems.addAll(urlProblems("The token URL", oauth2.tokenUrl()));
            if (oauth2.clientId() == null || oauth2.clientId().isBlank()) {
                problems.add("The OAuth2 client id is required");
            }
            if (oauth2.clientSecret() == null || !References.isReference(oauth2.clientSecret())) {
                problems.add("The OAuth2 client secret is a reference to an environment variable, e.g."
                        + " ${FHIR_CLIENT_SECRET}, never the secret itself: nothing secret is written to the workspace");
            }
            if (!OAUTH_AUTHENTICATION.contains(oauth2.clientAuthentication())) {
                problems.add("The OAuth2 client authentication is BASIC or POST");
            }
            if (headers.keySet().stream().anyMatch("Authorization"::equalsIgnoreCase)) {
                problems.add("An Authorization header and OAuth2 are both set; the access token is sent as the"
                        + " Authorization header, so remove one of them");
            }
        }
        if (!problems.isEmpty()) {
            throw WorkbenchException.invalid(problems);
        }
        return new ServerProfile(profile.id(), profile.name().trim(), profile.baseUrl().trim(), headers, oauth2, version,
                profile.note(), profile.lastCheck());
    }

    private boolean isSecret(String header) {
        return connection.redactHeaders().stream().anyMatch(h -> h.equalsIgnoreCase(header));
    }

    private static List<String> urlProblems(String what, String url) {
        if (url == null || url.isBlank()) {
            return List.of(what + " is required");
        }
        try {
            URI uri = URI.create(url.trim());
            String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
            if (!scheme.equals("http") && !scheme.equals("https") || uri.getHost() == null) {
                return List.of(what + " '" + url + "' must be an http or https URL with a host");
            }
            if (uri.getRawUserInfo() != null) {
                return List.of(what + " must not contain credentials");
            }
            if (uri.getRawQuery() != null || uri.getRawFragment() != null) {
                return List.of(what + " must not have a query or a fragment");
            }
            return List.of();
        } catch (IllegalArgumentException e) {
            return List.of(what + " '" + url + "' is no URL: " + e.getMessage());
        }
    }

    private static String text(JsonNode node) {
        return node == null || node.isNull() || !node.isValueNode() || node.asText().isBlank() ? null : node.asText();
    }

    private static int indexOf(List<ServerProfile> servers, String id) {
        for (int i = 0; i < servers.size(); i++) {
            if (servers.get(i).id().equals(id)) {
                return i;
            }
        }
        throw WorkbenchException.notFound("server", id);
    }
}
