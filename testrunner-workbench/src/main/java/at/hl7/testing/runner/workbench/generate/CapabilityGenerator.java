package at.hl7.testing.runner.workbench.generate;

import at.hl7.testing.runner.core.content.FhirElement;
import at.hl7.testing.runner.core.model.Action;
import at.hl7.testing.runner.core.model.Assertion;
import at.hl7.testing.runner.core.model.Body;
import at.hl7.testing.runner.core.model.Check;
import at.hl7.testing.runner.core.model.ContentFormat;
import at.hl7.testing.runner.core.model.FhirVersion;
import at.hl7.testing.runner.core.model.FixtureDefinition;
import at.hl7.testing.runner.core.model.Operation;
import at.hl7.testing.runner.core.model.Operator;
import at.hl7.testing.runner.core.model.TestDefinition;
import at.hl7.testing.runner.core.model.TestScript;
import at.hl7.testing.runner.core.spi.AuthoringInfo;
import at.hl7.testing.runner.core.spi.FhirVersionRegistry;
import at.hl7.testing.runner.core.spi.FhirVersionSupport;
import at.hl7.testing.runner.core.spi.TestScriptFormatException;
import at.hl7.testing.runner.workbench.generator.Artifact;
import at.hl7.testing.runner.workbench.generator.GenerationContext;
import at.hl7.testing.runner.workbench.generator.GenerationException;
import at.hl7.testing.runner.workbench.generator.GenerationRequest;
import at.hl7.testing.runner.workbench.generator.GenerationResult;
import at.hl7.testing.runner.workbench.generator.Generator;
import at.hl7.testing.runner.workbench.generator.GeneratorInfo;
import at.hl7.testing.runner.workbench.generator.GeneratorOption;
import at.hl7.testing.runner.workbench.generator.TargetKind;
import jakarta.annotation.Nonnull;
import jakarta.annotation.Nullable;

import java.time.Clock;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The generator of this repository that turns <b>a CapabilityStatement</b> into smoke TestScripts (ADR-0034, ADR-0028 P4): one
 * TestScript for each resource type the statement declares, with a test for each interaction it declares for it – read, vread,
 * update, history of an instance and of the type, search of the type, create followed by delete – and one for the server itself
 * (its CapabilityStatement). Each test sends the request and checks the status and the type of the resource that comes back,
 * nothing more: it says that the server does what it declares, not that what it answers is right.
 *
 * <p><b>Fixtures are the suite's Example Instances.</b> A test that needs a resource uses {@code <Type>-<id>.json} of the suite –
 * the generator is told the names in the suite, not their content – which the TestScript creates before its tests and deletes
 * after them (autocreate, autodelete). Where there is no Example Instance of the type, or the statement declares no create to
 * make the resource with, those tests are <em>not written</em> and the notes say so; so are the interactions it does not
 * exercise (patch, conditional ones, search parameters, operations, the system's transaction and batch), which need values only
 * the author knows.
 *
 * <p>Deterministic: the same statement, options and names give the same result. The statement is <em>data</em>: it may name the
 * server's own URL, which is never copied (ADR-0037); what the TestScripts say about it is the software name and FHIR version.
 */
public final class CapabilityGenerator implements Generator {

    /** The id of this generator. */
    public static final String ID = "capability";

    static final String VERSION = "1.0";

    private static final Pattern TYPE = Pattern.compile("[A-Z][A-Za-z0-9]*");
    private static final String TYPE_OPTION = "resourceTypes";
    private static final String WRITES_OPTION = "writes";

    private final FhirVersionRegistry versions;
    private final Clock clock;

    public CapabilityGenerator(@Nonnull FhirVersionRegistry versions, @Nonnull Clock clock) {
        this.versions = versions;
        this.clock = clock;
    }

    @Override
    @Nonnull
    public GeneratorInfo info() {
        return new GeneratorInfo(ID, "From a CapabilityStatement", "Turns the CapabilityStatement of a server into smoke"
                + " TestScripts: one for each resource type it declares, with a test for each interaction it declares –"
                + " read, vread, update, history, search, create and delete – and one for the server itself. A test that"
                + " needs a resource uses an Example Instance of the suite; what cannot be tested without values only you"
                + " know is left out, and the notes say what.", VERSION, Set.of(TargetKind.CAPABILITY_STATEMENT),
                Set.of(FhirVersion.values()), List.of(
                new GeneratorOption(TYPE_OPTION, "Resource types", "The resource types to write TestScripts for, one per"
                        + " line; all that the statement declares if empty. The TestScript for the server itself is only"
                        + " written for all.", GeneratorOption.OptionType.TEXT, null, List.of(), false),
                new GeneratorOption(WRITES_OPTION, "Tests that write", "Whether to write the tests that create, update and"
                        + " delete resources on the server (create and delete the Example Instance of each type). Off: only"
                        + " the tests that read and search, which need no resource.", GeneratorOption.OptionType.BOOLEAN,
                        "true", List.of(), false)), true, true);
    }

    @Override
    @Nonnull
    public GenerationResult generate(@Nonnull GenerationRequest request, @Nonnull GenerationContext context) {
        context.checkCancelled();
        String text = request.target().kind() == TargetKind.CAPABILITY_STATEMENT ? request.target().text() : null;
        if (text == null || text.isBlank()) {
            throw new GenerationException("This generator takes the text of a CapabilityStatement; none was given");
        }
        FhirVersion version = request.version();
        FhirVersionSupport support = versions.get(version).orElseThrow(() -> new GenerationException(
                "There is no module for FHIR " + version));
        context.progress("Reading the CapabilityStatement", 0.05);
        Statement statement = read(text);
        List<String> notes = new ArrayList<>();
        FhirVersion stated = fhirVersionOf(statement);
        if (stated != null && stated != version) {
            notes.add("The statement says FHIR " + statement.fhirVersion() + ", the TestScripts are for FHIR " + version
                    + ": generate again for the version of the server");
        }
        List<String> wanted = Arrays.stream(request.option(TYPE_OPTION, "").split("\\R")).map(String::trim)
                .filter(s -> !s.isEmpty()).distinct().toList();
        List<String> declared = statement.resources().stream().map(Resource::type).toList();
        List<String> unknown = wanted.stream().filter(t -> !declared.contains(t)).toList();
        if (!unknown.isEmpty()) {
            throw new GenerationException("The statement declares no resource type " + unknown + "; it declares " + declared);
        }
        boolean writes = request.flag(WRITES_OPTION, true);
        List<Resource> chosen = statement.resources().stream().filter(r -> wanted.isEmpty() || wanted.contains(r.type()))
                .toList();
        notes.add("The statement declares " + declared.size() + " resource type" + (declared.size() == 1 ? "" : "s")
                + (declared.isEmpty() ? "" : " (" + String.join(", ", declared) + ")") + (wanted.isEmpty() ? ""
                : "; TestScripts for " + chosen.size() + " of them, as chosen"));

        Set<String> taken = new LinkedHashSet<>(request.existingNames());
        List<Artifact> artifacts = new ArrayList<>();
        int done = 0;
        for (Resource resource : chosen) {
            context.checkCancelled();
            context.progress("Writing the TestScript for " + resource.type(), 0.1 + 0.8 * done++ / Math.max(1, chosen.size()));
            Script script = script(resource, request.existingNames(), writes);
            if (script.tests().isEmpty()) {
                notes.add(resource.type() + ": no TestScript – " + (script.notes().isEmpty()
                        ? "the statement declares no interaction for it" : String.join("; ", script.notes())));
                continue;
            }
            artifacts.add(artifact(support, version, statement, "capability-" + resource.type().toLowerCase(Locale.ROOT),
                    "A smoke test of what the statement declares for " + resource.type(), script, taken));
        }
        if (wanted.isEmpty()) {
            context.checkCancelled();
            List<String> serverNotes = new ArrayList<>();
            if (statement.systemInteractions().contains("transaction") || statement.systemInteractions().contains("batch")) {
                serverNotes.add("transaction and batch are declared and not tested: they need a Bundle of requests that only you"
                        + " can choose");
            }
            if (statement.systemInteractions().contains("search-system") || statement.systemInteractions().contains(
                    "history-system")) {
                serverNotes.add("search-system and history-system are declared and not tested: a request for the whole server"
                        + " has no resource type to build its address from; write it by hand");
            }
            Script server = new Script(List.of(), List.of(new TestDefinition("capabilities", "The server answers"
                    + " GET [base]/metadata with a CapabilityStatement", List.of(
                    Operation.builder().type("capabilities").description("GET [base]/metadata").build(),
                    status("200", "The status is 200"), resource("CapabilityStatement")))), serverNotes);
            artifacts.add(artifact(support, version, statement, "capability-server",
                    "A smoke test of the server's own interface", server, taken));
        }
        if (artifacts.isEmpty()) {
            throw new GenerationException("Nothing could be written: " + String.join("; ", notes));
        }
        if (artifacts.size() > context.maxArtifacts()) {
            throw new GenerationException("The result has " + artifacts.size() + " TestScripts, more than the limit of "
                    + context.maxArtifacts() + ": choose the resource types to write (the option " + TYPE_OPTION + ")");
        }
        for (Artifact artifact : artifacts) {
            if (artifact.content().length() > context.maxArtifactCharacters()) {
                throw new GenerationException("The TestScript " + artifact.name() + " has " + artifact.content().length()
                        + " characters, more than the limit of " + context.maxArtifactCharacters());
            }
        }
        notes.add("Not exercised, because they need values only you know: search parameters, operations ($name), patch and the"
                + " conditional interactions. Each test checks the status and the type of what comes back, not its content");
        context.progress("Done", 1.0);
        return new GenerationResult(artifacts, notes);
    }

    // ---- the statement

    /** One resource type of the server's interface. */
    private record Resource(String type, Set<String> interactions, int searchParameters, int operations) {

        boolean declares(String interaction) {
            return interactions.contains(interaction);
        }
    }

    private record Statement(@Nullable String fhirVersion, @Nullable String software, List<Resource> resources,
                             Set<String> systemInteractions) {
    }

    private static Statement read(String text) {
        FhirElement root;
        try {
            root = FhirElement.of(Body.of(text, text.stripLeading().startsWith("<") ? "application/fhir+xml"
                    : "application/fhir+json"));
        } catch (IllegalArgumentException e) {
            throw new GenerationException("The text is neither a JSON nor an XML resource: " + e.getMessage());
        }
        String type = root.valueOf("resourceType").orElse(null);
        if (!"CapabilityStatement".equals(type)) {
            throw new GenerationException("The text is " + (type == null ? "no FHIR resource" : "a " + type)
                    + ", not a CapabilityStatement");
        }
        Map<String, Resource> resources = new LinkedHashMap<>();
        Set<String> system = new TreeSet<>();
        boolean serverInterface = false;
        for (FhirElement rest : root.all("rest")) {
            if (!"server".equals(rest.valueOf("mode").orElse(null))) {
                continue;
            }
            serverInterface = true;
            rest.all("interaction").forEach(i -> i.valueOf("code").ifPresent(system::add));
            for (FhirElement resource : rest.all("resource")) {
                String name = resource.valueOf("type").orElse(null);
                if (name == null) {
                    continue;
                }
                Set<String> interactions = new TreeSet<>();
                resource.all("interaction").forEach(i -> i.valueOf("code").ifPresent(interactions::add));
                Resource previous = resources.get(name);
                if (previous != null) { // declared twice (two rest elements): what either says
                    interactions.addAll(previous.interactions());
                }
                resources.put(name, new Resource(name, interactions, resource.all("searchParam").size(),
                        resource.all("operation").size()));
            }
        }
        if (!serverInterface) {
            throw new GenerationException("The CapabilityStatement declares no server interface (rest.mode = server): there"
                    + " is nothing to test");
        }
        String software = root.all("software").stream().findFirst().map(s -> (s.valueOf("name").orElse("") + " "
                + s.valueOf("version").orElse("")).trim()).filter(s -> !s.isEmpty()).orElse(null);
        return new Statement(root.valueOf("fhirVersion").orElse(null), software, List.copyOf(resources.values()),
                Set.copyOf(system));
    }

    /** The FHIR version the statement says it is, {@code null} if it says none or one this workbench does not know. */
    @Nullable
    private static FhirVersion fhirVersionOf(Statement statement) {
        if (statement.fhirVersion() == null) {
            return null;
        }
        Matcher majorMinor = Pattern.compile("^(\\d+\\.\\d+)").matcher(statement.fhirVersion().trim());
        try {
            return FhirVersion.parse(majorMinor.find() ? majorMinor.group(1) : statement.fhirVersion());
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    // ---- one resource type

    /** An Example Instance of the suite: {@code Patient-pat-1.json} is {@code Patient/pat-1}. */
    private record Example(String reference, boolean xml) {
    }

    private record Script(List<FixtureDefinition> fixtures, List<TestDefinition> tests, List<String> notes) {
    }

    /** The Example Instance of the suite for a type: the first by name, JSON before XML; none if the suite has none. */
    private static Optional<Example> example(String type, Set<String> names) {
        if (type.equals("TestScript")) {
            return Optional.empty(); // the names of TestScripts and Example Instances of the suite are not told apart
        }
        Pattern pattern = Pattern.compile(Pattern.quote(type) + "-(.+)\\.(json|xml)");
        List<String> files = names.stream().filter(name -> pattern.matcher(name).matches()).sorted().toList();
        String chosen = files.stream().filter(name -> name.endsWith(".json")).findFirst()
                .orElse(files.isEmpty() ? null : files.getFirst());
        if (chosen == null) {
            return Optional.empty();
        }
        Matcher matcher = pattern.matcher(chosen);
        matcher.matches();
        return Optional.of(new Example(type + "/" + matcher.group(1), matcher.group(2).equals("xml")));
    }

    private Script script(Resource resource, Set<String> names, boolean writes) {
        String type = resource.type();
        List<String> notes = new ArrayList<>();
        if (!TYPE.matcher(type).matches()) {
            return new Script(List.of(), List.of(), List.of("'" + type + "' is no resource type name"));
        }
        Example example = example(type, names).orElse(null);
        String media = example != null && example.xml() ? "xml" : "json";
        List<TestDefinition> tests = new ArrayList<>();
        List<FixtureDefinition> fixtures = new ArrayList<>();

        boolean instance = example != null && writes && resource.declares("create");
        List<String> needsInstance = new ArrayList<>();
        if (resource.declares("read")) {
            needsInstance.add("read");
        }
        if (resource.declares("vread")) {
            needsInstance.add("vread");
        }
        if (resource.declares("update")) {
            needsInstance.add("update");
        }
        if (resource.declares("history-instance")) {
            needsInstance.add("history-instance");
        }
        if (instance) {
            fixtures.add(new FixtureDefinition("example", true, resource.declares("delete"), example.reference()));
            if (!resource.declares("delete")) {
                notes.add("The statement declares no delete: the Example Instance " + example.reference() + " the TestScript"
                        + " creates stays on the server");
            }
            if (needsInstance.contains("read")) {
                tests.add(test("read", "Reads the resource the TestScript created",
                        op("read", type, media).targetId("example").description("GET " + type + "/[id]").build(),
                        status("200", "The status is 200"), resource(type)));
            }
            if (needsInstance.contains("vread")) {
                tests.add(test("vread", "Reads a version of the resource the TestScript created",
                        op("read", type, media).targetId("example").responseId("head").description("GET " + type + "/[id]")
                                .build(),
                        status("200", "The status is 200"),
                        op("vread", type, media).targetId("head").description("GET " + type + "/[id]/_history/[version]")
                                .build(),
                        status("200", "The status is 200"), resource(type)));
            }
            if (needsInstance.contains("update")) {
                tests.add(test("update", "Updates the resource the TestScript created, with the same content",
                        op("update", type, media).sourceId("example").targetId("example").contentType(media)
                                .description("PUT " + type + "/[id]").build(),
                        status("200", "The status is 200"), resource(type)));
            }
            if (needsInstance.contains("history-instance")) {
                tests.add(test("history-instance", "Reads the history of the resource the TestScript created",
                        op("history", type, media).targetId("example").description("GET " + type + "/[id]/_history").build(),
                        status("200", "The status is 200"), resource("Bundle")));
            }
        } else if (!needsInstance.isEmpty()) {
            notes.add(needsInstance + " not written: they need a resource on the server, and " + whyNoInstance(resource,
                    example, writes, type));
        }
        if (resource.declares("search-type")) {
            tests.add(test("search-type", "Searches the type without a parameter",
                    op("search", type, media).description("GET " + type).build(), status("200", "The status is 200"),
                    resource("Bundle")));
        }
        if (resource.declares("history-type")) {
            tests.add(test("history-type", "Reads the history of the type",
                    op("history", type, media).params("/_history").description("GET " + type + "/_history").build(),
                    status("200", "The status is 200"), resource("Bundle")));
        }
        if (resource.declares("create")) {
            if (example != null && writes) {
                fixtures.add(new FixtureDefinition("new", false, false, example.reference()));
                List<Action> actions = new ArrayList<>(List.of(
                        op("create", type, media).sourceId("new").contentType(media).responseId("created")
                                .description("POST " + type).build(),
                        status("201", "The status is 201"), resource(type)));
                if (resource.declares("delete")) {
                    actions.add(op("delete", type, media).targetId("created").description("DELETE " + type + "/[id]").build());
                    actions.add(Assertion.builder(new Check.ResponseCode("200,204")).operator(Operator.IN)
                            .description("The status is 200 or 204").build());
                    actions.add(op("read", type, media).targetId("created").description("GET " + type + "/[id]").build());
                    actions.add(Assertion.builder(new Check.ResponseCode("404,410")).operator(Operator.IN)
                            .description("The deleted resource is gone: the status is 404 or 410").build());
                } else {
                    notes.add("The statement declares no delete: the resource the test create makes stays on the server");
                }
                tests.add(new TestDefinition(resource.declares("delete") ? "create-and-delete" : "create",
                        resource.declares("delete") ? "Creates a resource, deletes it and finds it gone"
                                : "Creates a resource", actions));
            } else {
                notes.add("create not written: " + (writes ? "the suite has no Example Instance of " + type + " (a file named "
                        + type + "-<id>.json in Example_Instances) to create" : "the option for tests that write is off"));
            }
        } else if (resource.declares("delete")) {
            notes.add("delete not written: it needs a resource that the TestScript made, and the statement declares no create");
        }
        List<String> left = new ArrayList<>();
        for (String interaction : List.of("patch")) {
            if (resource.declares(interaction)) {
                left.add(interaction);
            }
        }
        if (!left.isEmpty()) {
            notes.add(left + " not written: a patch needs a document that says what to change");
        }
        if (resource.searchParameters() > 0) {
            notes.add(resource.searchParameters() + " search parameter" + (resource.searchParameters() == 1 ? " is" : "s are")
                    + " declared and not exercised: a value that finds something is yours to choose");
        }
        if (resource.operations() > 0) {
            notes.add(resource.operations() + " operation" + (resource.operations() == 1 ? " is" : "s are") + " declared"
                    + " and not exercised: they need parameters");
        }
        if (instance && example.xml()) {
            notes.add("The Example Instance is XML, so the requests ask for and send XML");
        }
        if (!fixtures.isEmpty()) {
            notes.add("The Example Instance " + example.reference() + " is used as it is: it has to be a resource of the FHIR"
                    + " version of the TestScript, and the server has to accept it");
        }
        return new Script(fixtures, tests, notes);
    }

    private static String whyNoInstance(Resource resource, Example example, boolean writes, String type) {
        if (!writes) {
            return "the option for tests that write is off";
        }
        if (!resource.declares("create")) {
            return "the statement declares no create to make one with";
        }
        return "the suite has no Example Instance of " + type + " (a file named " + type + "-<id>.json in Example_Instances)";
    }

    // ---- building blocks

    private static Operation.Builder op(String type, String resource, String media) {
        return Operation.builder().type(type).resource(resource).accept(media);
    }

    private static Assertion status(String codes, String description) {
        return Assertion.builder(new Check.ResponseCode(codes)).description(description).build();
    }

    private static Assertion resource(String type) {
        return Assertion.builder(new Check.Resource(type)).description("The body is a " + type).build();
    }

    private static TestDefinition test(String name, String description, Action... actions) {
        return new TestDefinition(name, description, List.of(actions));
    }

    // ---- the TestScript

    private Artifact artifact(FhirVersionSupport support, FhirVersion version, Statement statement, String slug, String what,
                              Script script, Set<String> taken) {
        String file = unique("TestScript-" + slug, ".json", taken);
        String id = file.substring("TestScript-".length(), file.length() - ".json".length());
        TestScript model = TestScript.builder(version).id(id).url("urn:workbench:testscript:" + id)
                .name("Generated" + pascal(id)).fixtures(script.fixtures()).tests(script.tests()).build();
        String description = "Generated by the workbench generator '" + ID + "' " + VERSION + " from a CapabilityStatement"
                + (statement.software() == null && statement.fhirVersion() == null ? "" : " (" + (statement.software() == null
                ? "" : statement.software() + ", ") + (statement.fhirVersion() == null ? "" : "FHIR " + statement.fhirVersion())
                + ")") + " on " + clock.instant() + ". " + what + ": it checks the status and the type of what the server"
                + " answers, not its content.";
        String text;
        try {
            text = support.writeTestScript(model, AuthoringInfo.draft().withDate(clock.instant())
                    .withDescription(description)).text();
        } catch (TestScriptFormatException | UnsupportedOperationException e) {
            throw new GenerationException("The TestScript cannot be written for FHIR " + version + ": " + e.getMessage(), e);
        }
        taken.add(file);
        List<String> notes = new ArrayList<>(script.notes());
        notes.addFirst(what);
        return Artifact.testScript(id, file, version, ContentFormat.JSON, text, notes);
    }

    private static String unique(String stem, String extension, Set<String> taken) {
        String candidate = stem;
        for (int n = 2; taken.contains(candidate + extension); n++) {
            candidate = stem + "-" + n;
        }
        return candidate + extension;
    }

    private static String pascal(String slug) {
        StringBuilder out = new StringBuilder();
        for (String part : slug.split("-")) {
            if (!part.isEmpty()) {
                out.append(Character.toUpperCase(part.charAt(0))).append(part.substring(1));
            }
        }
        return out.toString();
    }
}
