package at.hl7.testing.runner.core.engine;

import at.hl7.testing.runner.core.config.FhirServerConfig;
import at.hl7.testing.runner.core.config.ReferenceRewriting;
import at.hl7.testing.runner.core.content.ResourceContent;
import at.hl7.testing.runner.core.http.JdkHttpTransport;
import at.hl7.testing.runner.core.model.Action;
import at.hl7.testing.runner.core.model.Assertion;
import at.hl7.testing.runner.core.model.Body;
import at.hl7.testing.runner.core.model.CapabilityRequirement;
import at.hl7.testing.runner.core.model.Check;
import at.hl7.testing.runner.core.model.Destination;
import at.hl7.testing.runner.core.model.FixtureDefinition;
import at.hl7.testing.runner.core.model.Operation;
import at.hl7.testing.runner.core.model.ProfileDeclaration;
import at.hl7.testing.runner.core.model.RequestHeader;
import at.hl7.testing.runner.core.model.TestDefinition;
import at.hl7.testing.runner.core.model.TestScript;
import at.hl7.testing.runner.core.model.VariableDefinition;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;

/**
 * Checks that are independent of the FHIR version and need the whole TestScript, run before anything is sent to
 * the server. Each problem found here would make the TestScript fail in every run, so it is reported at once,
 * before a fixture is created on the server.
 */
final class TestScriptChecks {

    private static final String NOT_SENT = " is not sent; the HTTP client sets this header itself";

    private TestScriptChecks() {
    }

    /**
     * @param fixtureResources the resource of each fixture that has one, by fixture id
     * @param builtIn          the names of the values the runner provides, without {@link VariableResolver#BUILT_IN}
     * @return a description of every problem, empty if the TestScript can be run
     */
    static List<String> problems(TestScript testScript, Map<String, Body> fixtureResources, Set<String> builtIn) {
        return problems(testScript, fixtureResources, builtIn, Map.of());
    }

    /**
     * @param leftOut where each responseId and requestId is kept by a test that is not selected
     *                ({@code testrunner.select.tests}, see {@link #keptBy}), to say so when a selected action needs it
     */
    static List<String> problems(TestScript testScript, Map<String, Body> fixtureResources, Set<String> builtIn,
                                 Map<String, String> leftOut) {
        List<String> problems = new ArrayList<>();
        Map<String, String> ids = new HashMap<>();
        for (FixtureDefinition fixture : testScript.fixtures()) {
            unique(ids, fixture.id(), "fixture", problems);
        }
        allActions(testScript).forEach(action -> {
            if (action instanceof Operation operation) {
                unique(ids, operation.responseId(), "responseId", problems);
                unique(ids, operation.requestId(), "requestId", problems);
            }
        });
        problems.addAll(destinationProblems(testScript));
        Set<String> variableNames = new HashSet<>();
        for (VariableDefinition variable : testScript.variables()) {
            if (!variableNames.add(variable.name())) {
                problems.add("Variable '" + variable.name() + "' is defined twice");
            }
            long sources = Stream.of(variable.expression(), variable.path(), variable.headerField())
                    .filter(v -> v != null).count();
            if (sources > 1) {
                problems.add("Variable '" + variable.name() + "' has more than one of expression, path and headerField");
            }
            if (sources == 0 && variable.defaultValue() == null) {
                problems.add("Variable '" + variable.name() + "' has neither expression, path, headerField nor defaultValue");
            }
        }
        problems.addAll(new References(testScript, fixtureResources, builtIn, leftOut).problems());
        return problems;
    }

    /** The placeholders in the text values of a fixture resource; none if it cannot be read. */
    static List<String> placeholdersOf(Body body) {
        return References.placeholders(body);
    }

    /**
     * Every place an action or variable names a fixture or a kept response or request by id, in the order the actions
     * run: {@code sourceId}, {@code targetId}, {@code compareToSourceId}, {@code minimumId} and {@code variable.sourceId}.
     * What an id is – a fixture, a responseId, nothing – is for the caller to tell.
     */
    static List<Use> uses(TestScript testScript) {
        List<Use> uses = new ArrayList<>();
        for (VariableDefinition variable : testScript.variables()) {
            if (variable.sourceId() != null) {
                uses.add(new Use(variable.sourceId(), "Variable '" + variable.name() + "'", "sourceId"));
            }
        }
        for (Step step : Step.all(testScript)) {
            switch (step.action()) {
                case Operation operation -> {
                    use(uses, operation.sourceId(), step, "sourceId");
                    use(uses, operation.targetId(), step, "targetId");
                }
                case Assertion assertion -> {
                    use(uses, assertion.sourceId(), step, "sourceId");
                    use(uses, assertion.compareToSourceId(), step, "compareToSourceId");
                    if (assertion.check() instanceof Check.MinimumId minimum) {
                        use(uses, minimum.fixtureId(), step, "minimumId");
                    }
                }
            }
        }
        return uses;
    }

    private static void use(List<Use> uses, String id, Step step, String element) {
        if (id != null) {
            uses.add(new Use(id, step.where(), element));
        }
    }

    /**
     * An id named by an action or a variable.
     *
     * @param id      the id, possibly with a placeholder
     * @param where   the place, e.g. {@code Test 'create', action 1}, or {@code Variable 'pid'}
     * @param element the element that names it, e.g. {@code sourceId}
     */
    record Use(String id, String where, String element) {
    }

    /** Where each responseId and requestId of these tests is kept, e.g. {@code Test 'create', action 1}. */
    static Map<String, String> keptBy(List<TestDefinition> tests) {
        Map<String, String> kept = new HashMap<>();
        for (TestDefinition test : tests) {
            for (int i = 0; i < test.actions().size(); i++) {
                if (test.actions().get(i) instanceof Operation operation) {
                    String where = "Test '" + test.name() + "', action " + (i + 1);
                    if (operation.responseId() != null) {
                        kept.putIfAbsent(operation.responseId(), where);
                    }
                    if (operation.requestId() != null) {
                        kept.putIfAbsent(operation.requestId(), where);
                    }
                }
            }
        }
        return kept;
    }

    /**
     * Checks every action, walking them in the order they run (setup, tests, teardown): the {@link ActionRules} (an
     * operation that cannot be built, an operator its check does not allow), and every id and name the action refers
     * to – the sources ({@code sourceId}, {@code targetId}, {@code compareToSourceId}, {@code minimumId},
     * {@code variable.sourceId}), the {@code ${…}} placeholders – also those in fixture resources – and
     * {@code validateProfileId}.
     *
     * <p>Only what fails in every run is reported. A response or request kept by a later operation is never there in
     * time; one kept by an earlier operation may be missing too (its test stopped), but that shows only while running.
     */
    private static final class References {

        private final TestScript testScript;
        private final Map<String, Body> fixtureResources;
        private final Set<String> builtIn;
        private final Map<String, String> leftOut;
        private final Map<String, VariableDefinition> variables = new HashMap<>();
        private final Set<String> fixtureIds = new HashSet<>();
        private final Set<String> autocreated = new HashSet<>();
        private final Map<String, List<String>> fixturePlaceholders = new HashMap<>();
        /** Where each responseId and requestId is kept, e.g. {@code Test 'read', action 2}. */
        private final Map<String, String> keptIds = new HashMap<>();
        private final Set<String> requestIds = new HashSet<>();
        private final Set<String> profiles = new LinkedHashSet<>();
        private final Set<String> reported = new HashSet<>();
        private final List<String> problems = new ArrayList<>();
        /** The responseIds and requestIds kept before the action being checked. */
        private final Set<String> kept = new HashSet<>();
        private boolean operationBefore;

        References(TestScript testScript, Map<String, Body> fixtureResources, Set<String> builtIn,
                   Map<String, String> leftOut) {
            this.testScript = testScript;
            this.fixtureResources = fixtureResources;
            this.builtIn = builtIn;
            this.leftOut = leftOut;
            testScript.variables().forEach(v -> variables.putIfAbsent(v.name(), v));
            for (FixtureDefinition fixture : testScript.fixtures()) {
                fixtureIds.add(fixture.id());
                if (fixture.autocreate()) {
                    autocreated.add(fixture.id());
                }
            }
            fixtureResources.forEach((id, body) -> fixturePlaceholders.put(id, placeholders(body)));
            testScript.profiles().stream().map(ProfileDeclaration::id).forEach(profiles::add);
        }

        List<String> problems() {
            List<Step> steps = steps();
            for (Step step : steps) {
                if (step.action() instanceof Operation operation) {
                    if (operation.responseId() != null) {
                        keptIds.putIfAbsent(operation.responseId(), step.where());
                    }
                    if (operation.requestId() != null) {
                        keptIds.putIfAbsent(operation.requestId(), step.where());
                        requestIds.add(operation.requestId());
                    }
                }
            }
            // autocreated fixtures are resolved before the first action
            for (FixtureDefinition fixture : testScript.fixtures()) {
                if (fixture.autocreate()) {
                    placeholdersUsed("Fixture '" + fixture.id() + "' (autocreate)",
                            fixturePlaceholders.getOrDefault(fixture.id(), List.of()));
                }
            }
            steps.forEach(this::check);
            return problems;
        }

        private void check(Step step) {
            String where = step.where();
            List<String> used = new ArrayList<>();
            switch (step.action()) {
                case Operation operation -> {
                    operation.withValues(collectInto(used));
                    ActionRules.problems(operation).forEach(p -> problems.add(where + ": " + p));
                    source(where, "sourceId", operation.sourceId(), used);
                    source(where, "targetId", operation.targetId(), used);
                }
                case Assertion assertion -> {
                    assertion.withValues(collectInto(used));
                    ActionRules.problems(assertion).forEach(p -> problems.add(where + ": " + p));
                    if (assertion.sourceId() == null && !operationBefore) {
                        problems.add(where + ": the assertion has no sourceId and no operation runs before it, so"
                                + " there is no " + (AssertionEvaluator.onRequest(assertion) ? "request" : "response")
                                + " to check");
                    }
                    source(where, "sourceId", assertion.sourceId(), used);
                    source(where, "compareToSourceId", assertion.compareToSourceId(), used);
                    if (assertion.check() instanceof Check.MinimumId minimum) {
                        source(where, "minimumId", minimum.fixtureId(), used);
                    }
                    if (assertion.check() instanceof Check.ValidateProfile profile && !dynamic(profile.profileId())
                            && !profiles.contains(profile.profileId())) {
                        problems.add(where + ": validateProfileId '" + profile.profileId() + "' is not declared in"
                                + " TestScript.profile" + (profiles.isEmpty() ? " (the TestScript declares no profiles)"
                                : " (declared: " + profiles + ")"));
                    }
                }
            }
            placeholdersUsed(where, used);
            if (step.action() instanceof Operation operation) {
                operationBefore = true;
                if (operation.responseId() != null) {
                    kept.add(operation.responseId());
                }
                if (operation.requestId() != null) {
                    kept.add(operation.requestId());
                }
            }
        }

        /** Checks a source named by an action; a fixture's placeholders are resolved when it is used. */
        private void source(String where, String kind, String id, List<String> used) {
            if (id == null || dynamic(id)) {
                return;
            }
            if (fixtureResources.containsKey(id)) {
                if (kind.equals("targetId") && !autocreated.contains(id)) {
                    problems.add(where + ": targetId '" + id + "' is a fixture without autocreate, so it has no id on"
                            + " the server");
                } else if (!autocreated.contains(id)) {
                    usedFixture(id, where, used);
                }
            } else if (keptIds.containsKey(id)) {
                if (!kept.contains(id)) {
                    problems.add(where + ": " + kind + " '" + id + "' is not there yet, it is kept by "
                            + keptIds.get(id));
                } else if (kind.equals("targetId") && requestIds.contains(id)) {
                    problems.add(where + ": targetId '" + id + "' is a requestId; use the responseId of that"
                            + " operation to address what it created");
                }
            } else if (!leftOut.containsKey(id) || reported.add("left out " + id)) {
                problems.add(where + ": " + kind + " " + unknown(id));
            }
        }

        /**
         * Checks the placeholders used by an action: each must be defined, and a variable must be able to find its
         * source at this point. A variable on a fixture brings in that fixture's placeholders.
         */
        private void placeholdersUsed(String where, List<String> names) {
            Deque<String> todo = new ArrayDeque<>(names);
            Set<String> seen = new HashSet<>();
            while (!todo.isEmpty()) {
                String name = todo.poll();
                if (!seen.add(name) || !defined(name, where)) {
                    continue;
                }
                VariableDefinition variable = variables.get(name);
                if (variable == null
                        || (variable.expression() == null && variable.path() == null && variable.headerField() == null)) {
                    continue; // a value of the runner, or only a defaultValue
                }
                String source = variable.sourceId();
                String prefix = where + ": variable '" + name + "' reads ";
                if (source == null) {
                    if (!operationBefore) {
                        problems.add(prefix + "the last response, but no operation runs before");
                    }
                } else if (fixtureResources.containsKey(source)) {
                    if (variable.headerField() != null) {
                        problems.add(prefix + "header " + variable.headerField() + ", but '" + source
                                + "' is a fixture, not a response");
                    } else if (!autocreated.contains(source)) {
                        List<String> fromFixture = new ArrayList<>();
                        usedFixture(source, where, fromFixture);
                        todo.addAll(fromFixture);
                    }
                } else if (leftOut.containsKey(source)) {
                    if (reported.add("left out " + source)) {
                        problems.add(prefix + "'" + source + "', " + keptByLeftOut(source));
                    }
                } else if (!keptIds.containsKey(source)) {
                    problems.add(prefix + "sourceId " + unknown(source));
                } else if (!kept.contains(source)) {
                    problems.add(prefix + "'" + source + "', which is not there yet, it is kept by "
                            + keptIds.get(source));
                }
            }
        }

        /** Adds the placeholders of a fixture used here; an undefined one is reported naming the fixture. */
        private void usedFixture(String fixtureId, String where, List<String> used) {
            for (String name : fixturePlaceholders.get(fixtureId)) {
                if (defined(name, where + ", fixture '" + fixtureId + "'")) {
                    used.add(name);
                }
            }
        }

        /** Whether {@code name} is a variable or a value of the runner; reports it once if not. */
        private boolean defined(String name, String where) {
            if (name.startsWith(VariableResolver.BUILT_IN)) {
                if (builtIn.contains(name.substring(VariableResolver.BUILT_IN.length()))) {
                    return true;
                }
                if (reported.add(name)) {
                    problems.add("'${" + name + "}' (" + where + ") is no value of the runner; known: "
                            + builtIn.stream().sorted().map(n -> "${" + VariableResolver.BUILT_IN + n + "}").toList());
                }
                return false;
            }
            if (variables.containsKey(name)) {
                return true;
            }
            if (reported.add(name)) {
                problems.add("Variable '" + name + "' (" + where + ") is used but not defined by the TestScript");
            }
            return false;
        }

        private String unknown(String id) {
            if (fixtureIds.contains(id)) {
                return "'" + id + "' is a fixture without resource";
            }
            if (leftOut.containsKey(id)) {
                return "'" + id + "', " + keptByLeftOut(id);
            }
            return "'" + id + "' is neither a fixture nor the responseId or requestId of an operation";
        }

        /** Why an id kept by a test that is not selected is missing, and what to do. */
        private String keptByLeftOut(String id) {
            return "which is kept by " + leftOut.get(id) + ", a test that is not selected (testrunner.select.tests);"
                    + " select that test too";
        }

        private List<Step> steps() {
            return Step.all(testScript);
        }

        private static UnaryOperator<String> collectInto(List<String> names) {
            return text -> {
                names.addAll(VariableResolver.placeholders(text));
                return text;
            };
        }

        /** The placeholders in the text values of a fixture resource; none if it cannot be read. */
        private static List<String> placeholders(Body body) {
            if (!body.text().contains("${")) {
                return List.of();
            }
            List<String> names = new ArrayList<>();
            try {
                ResourceContent.replaceText(body, collectInto(names));
            } catch (IllegalArgumentException e) {
                return List.of(); // reported where the fixture is used
            }
            return names;
        }

        /** An id with a placeholder is only known when it is resolved. */
        private static boolean dynamic(String id) {
            return id.contains("${");
        }

    }

    /** An action and where it is, e.g. {@code Test 'read', action 2}. */
    private record Step(String where, Action action) {

        /** Every action in the order it runs: setup, tests, teardown. */
        static List<Step> all(TestScript testScript) {
            List<Step> steps = new ArrayList<>();
            add(steps, "Setup", testScript.setup());
            for (TestDefinition test : testScript.tests()) {
                add(steps, "Test '" + test.name() + "'", test.actions());
            }
            add(steps, "Teardown", testScript.teardown());
            return steps;
        }

        private static void add(List<Step> steps, String phase, List<Action> actions) {
            for (int i = 0; i < actions.size(); i++) {
                steps.add(new Step(phase + ", action " + (i + 1), actions.get(i)));
            }
        }
    }

    /**
     * Warnings about assertions the runner cannot evaluate ({@link ActionRules#unsupported}): {@code requestMethod},
     * {@code requestURL} and operator {@code manualEval}. Each is an {@code error} when it runs, as documented; the
     * warning shows it before anything is sent, so the author does not learn it only after the setup changed server
     * data. No {@code Load} error: the rest of the TestScript can still run, and a TestScript written for a test
     * engine that supports them stays usable here.
     *
     * <p>Also about request headers that are not sent, because the HTTP client sets them itself.
     *
     * @return a description of every such assertion and request header, naming its place
     */
    static List<String> unsupportedWarnings(TestScript testScript) {
        List<String> warnings = new ArrayList<>();
        for (Step step : Step.all(testScript)) {
            if (step.action() instanceof Assertion assertion) {
                String reason = ActionRules.unsupported(assertion);
                if (reason != null) {
                    warnings.add(step.where() + ": " + reason + "; the assertion will be an error when it runs");
                }
            }
            if (step.action() instanceof Operation operation) {
                operation.requestHeaders().stream().map(RequestHeader::field).filter(JdkHttpTransport::isSetByClient)
                        .forEach(field -> warnings.add(step.where() + ": requestHeader '" + field + "'" + NOT_SENT));
            }
        }
        return warnings;
    }

    /** Warnings about the headers configured for a server that are not sent, because the HTTP client sets them itself. */
    static List<String> headerWarnings(FhirServerConfig server) {
        return server.headers().keySet().stream().filter(JdkHttpTransport::isSetByClient).sorted()
                .map(name -> "The header '" + name + "' configured for " + server.base().orElse("no server") + NOT_SENT)
                .toList();
    }

    /**
     * Warnings about the order in which fixtures reach the server: a fixture sent by a create or update references a
     * fixture that only a later action creates. Such a reference names a resource the server does not have yet –
     * unless it exists there already, which is why this is a warning and no error. With
     * {@link ReferenceRewriting#ALL} the reference would be rewritten, but only once the referenced fixture was created.
     *
     * @param fixtureResources the resource of each fixture that has one, by fixture id
     * @return a description of every such reference, naming both actions
     */
    static List<String> orderWarnings(TestScript testScript, Map<String, Body> fixtureResources) {
        Map<String, String> fixtureByResource = new HashMap<>();
        Set<String> autocreated = new HashSet<>();
        for (FixtureDefinition fixture : testScript.fixtures()) {
            if (fixture.autocreate()) {
                autocreated.add(fixture.id());
            }
            Body body = fixtureResources.get(fixture.id());
            String reference = body == null ? null : resourceReference(body);
            if (reference != null) {
                fixtureByResource.putIfAbsent(reference, fixture.id());
            }
        }
        // where each fixture is created first by an operation
        Map<String, Integer> createdAt = new HashMap<>();
        List<Step> steps = Step.all(testScript);
        for (int i = 0; i < steps.size(); i++) {
            if (steps.get(i).action() instanceof Operation operation && FixtureManager.createsResource(operation)
                    && operation.sourceId() != null && !autocreated.contains(operation.sourceId())) {
                createdAt.putIfAbsent(operation.sourceId(), i);
            }
        }
        List<String> warnings = new ArrayList<>();
        Set<String> reported = new HashSet<>();
        for (int i = 0; i < steps.size(); i++) {
            if (!(steps.get(i).action() instanceof Operation operation) || !FixtureManager.createsResource(operation)
                    || operation.sourceId() == null || autocreated.contains(operation.sourceId())) {
                continue;
            }
            Body body = fixtureResources.get(operation.sourceId());
            if (body == null) {
                continue;
            }
            for (String reference : references(body)) {
                String target = fixtureByResource.get(FixtureManager.localReference(reference));
                Integer targetAt = target == null ? null : createdAt.get(target);
                if (target == null || target.equals(operation.sourceId()) || targetAt == null || targetAt < i
                        || !reported.add(operation.sourceId() + "->" + target)) {
                    continue;
                }
                warnings.add(steps.get(i).where() + " sends fixture '" + operation.sourceId() + "', which references "
                        + reference + " – but fixture '" + target + "' is only created by " + steps.get(targetAt).where()
                        + "; create it first, or give it autocreate");
            }
        }
        return warnings;
    }

    /** {@code Type/id} of a fixture resource, or {@code null} if it has no type and id. */
    private static String resourceReference(Body body) {
        try {
            String type = ResourceContent.resourceType(body);
            String id = ResourceContent.id(body);
            return type == null || id == null ? null : type + "/" + id;
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static Set<String> references(Body body) {
        try {
            return ResourceContent.references(body);
        } catch (IllegalArgumentException e) {
            return Set.of();
        }
    }

    /**
     * The destinations of a TestScript for several servers ({@link Destinations#several}): every operation must name
     * its {@code destination} – the specification defines no default –, and every index an operation or a capability
     * names must be declared in {@code TestScript.destination}, if any are declared; no index may be declared twice.
     * Whether the indexes are mapped to servers is checked when the TestScript is about to be sent
     * ({@link Destinations#map}), so a check needs no server. A TestScript for one server may name its destination or
     * not, declared or not.
     */
    private static List<String> destinationProblems(TestScript testScript) {
        List<String> problems = new ArrayList<>();
        Set<Integer> declared = new TreeSet<>();
        for (Destination destination : testScript.destinations()) {
            if (!declared.add(destination.index())) {
                problems.add("TestScript.destination " + destination.index() + " is declared twice");
            }
        }
        if (!Destinations.several(testScript)) {
            return problems;
        }
        for (Step step : Step.all(testScript)) {
            if (step.action() instanceof Operation operation) {
                if (operation.destination() == null) {
                    problems.add(step.where() + ": the operation names no destination, but the TestScript addresses"
                            + " several servers (destinations " + Destinations.indexes(testScript) + ")");
                } else if (!declared.isEmpty() && !declared.contains(operation.destination())) {
                    problems.add(step.where() + ": destination " + operation.destination() + " is not declared in"
                            + " TestScript.destination (declared: " + declared + ")");
                }
            }
        }
        for (CapabilityRequirement capability : testScript.capabilities()) {
            if (capability.destination() != null && !declared.isEmpty() && !declared.contains(capability.destination())) {
                problems.add("metadata.capability" + (capability.description() == null ? ""
                        : " '" + capability.description() + "'") + ": destination " + capability.destination()
                        + " is not declared in TestScript.destination (declared: " + declared + ")");
            }
        }
        return problems;
    }

    private static void unique(Map<String, String> ids, String id, String kind, List<String> problems) {
        if (id == null) {
            return;
        }
        String previous = ids.putIfAbsent(id, kind);
        if (previous != null) {
            problems.add("Duplicate id '" + id + "', used as " + previous + " and as " + kind
                    + "; fixture ids, responseIds and requestIds must be unique");
        }
    }

    private static Stream<Action> allActions(TestScript testScript) {
        return Stream.of(testScript.setup().stream(),
                        testScript.tests().stream().map(TestDefinition::actions).flatMap(List::stream),
                        testScript.teardown().stream())
                .flatMap(s -> s);
    }
}
