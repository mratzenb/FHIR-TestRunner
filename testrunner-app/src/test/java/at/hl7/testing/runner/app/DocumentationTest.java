package at.hl7.testing.runner.app;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.regex.MatchResult;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * What can be checked in the documentation and the skills without understanding them: links lead somewhere, the code and
 * the files they name exist, and versions are those of the build. ADRs, plans and reviews say what was true when they were
 * written, so only their links are checked.
 */
class DocumentationTest {

    private static final Path PROJECT = Path.of("..").toAbsolutePath().normalize();
    /** Folders that are not in the repository, by name or by path. */
    private static final Set<String> IGNORED = Set.of(".git", ".idea", "target", "node_modules", "testrunner-results");
    private static final Set<Path> IGNORED_PATHS = Stream.of("runs", ".workbench/explore", ".workbench/drafts",
            "testrunner-workbench-ui/node").map(PROJECT::resolve).collect(Collectors.toSet());
    private static final Path SKILLS = PROJECT.resolve(".claude/skills");
    private static final Set<String> WRITTEN_ONCE = Set.of("CHANGELOG.md", "review-2026-11.md", "release-plan.md",
            "testplan-plan.md", "improvement-review.md", "m-steps.md");

    /** Types of FHIR and of libraries that the documentation explains and the code does not name. */
    private static final Set<String> TYPES_OF_OTHERS = Set.of("TestPlan", "FhirVersionEnum", "UnresolvedAddressException",
            "AccessDeniedException", "RyukResourceReaper", "RepeatedTest");
    /** Named as something to add. */
    private static final Set<String> NOT_THERE_YET = Set.of("testdata/r6/");

    private static final Pattern FENCE = Pattern.compile("^( *)(```+).*?^ *\\2", Pattern.DOTALL | Pattern.MULTILINE);
    private static final Pattern CODE = Pattern.compile("`([^`\\n]+)`");
    private static final Pattern LINK = Pattern.compile("]\\(([^)\\s]+)\\)");
    private static final Pattern HEADING = Pattern.compile("^#+ +(.*?)\\s*$", Pattern.MULTILINE);
    private static final Pattern HTML_ANCHOR = Pattern.compile("\\b(?:id|name)=\"([^\"]+)\"");
    /**
     * A name with two capitals and a small letter, as most types have: {@code TestRunner}, not {@code R4} or {@code Load}. Not
     * a part of a name ({@code …AtCoreExample}) and no placeholder ({@code XxSupport}).
     */
    private static final Pattern TYPE_NAME = Pattern.compile(
            "(?<![\\w$<…-])(?!Xx)[A-Z][A-Za-z0-9]*[a-z][A-Za-z0-9]*[A-Z][A-Za-z0-9]*\\b(?![-<…])");
    private static final Pattern FILE = Pattern.compile("[\\w.-]+(?:/[\\w.-]+)+/?");
    private static final Pattern HAPI = Pattern.compile("HAPI (?:FHIR )?(\\d+\\.\\d+\\.\\d+)");
    private static final Pattern HAPI_IMAGE = Pattern.compile("(?:hapiproject/hapi:|HAPI (?:FHIR )?`?)(v\\d[\\w.-]*\\w)");
    private static final Pattern VALIDATOR = Pattern.compile("VALIDATOR_VERSION`, (?:now )?(\\d+\\.\\d+\\.\\d+)");

    /** The length up to which a skill is read as a whole without crowding out the work; what is longer goes into references/. */
    private static final int MOST_CHARACTERS_OF_A_SKILL = 10_000;

    @Test
    void everyLinkLeadsToAFileAndAHeadingThatExist() {
        Map<Path, Set<String>> anchors = new HashMap<>();
        List<String> dead = new ArrayList<>();
        for (Path file : markdown()) {
            String text = CODE.matcher(withoutFences(read(file))).replaceAll("");
            for (MatchResult link : LINK.matcher(text).results().toList()) {
                String[] target = link.group(1).split("#", 2);
                if (link.group(1).matches("[a-z]+:.*")) {
                    continue;
                }
                Path to = target[0].isEmpty() ? file : file.resolveSibling(target[0]).normalize();
                if (!Files.exists(to) || target.length == 2 && to.toString().endsWith(".md")
                        && !anchors.computeIfAbsent(to, DocumentationTest::anchors).contains(target[1])) {
                    dead.add(name(file) + ": " + link.group(1));
                }
            }
        }

        assertThat(dead).as("links to a file or a heading that does not exist").isEmpty();
    }

    @Test
    void theTypesNamedInTheDocumentationExist() {
        Set<String> known = files(file -> !file.toString().endsWith(".md") && isText(file)).stream()
                .flatMap(file -> Stream.concat(words(read(file)), words(file.getFileName().toString())))
                .collect(Collectors.toSet());

        assertThat(current().flatMap(file -> code(file).flatMap(code -> TYPE_NAME.matcher(code).results())
                .map(MatchResult::group).distinct().filter(name -> !known.contains(name) && !TYPES_OF_OTHERS.contains(name))
                .map(name -> name(file) + ": " + name)))
                .as("names in code font that are nowhere in the project").isEmpty();
    }

    @Test
    void theFilesNamedInTheDocumentationExist() {
        Set<String> top = files(file -> true).stream().map(file -> PROJECT.relativize(file).getName(0).toString())
                .collect(Collectors.toSet());

        assertThat(current().flatMap(file -> code(file).filter(code -> FILE.matcher(code).matches())
                .filter(path -> top.contains(path.substring(0, path.indexOf('/'))) && !path.contains("/target/"))
                .distinct().filter(path -> !Files.exists(PROJECT.resolve(path)) && !NOT_THERE_YET.contains(path)
                        && IGNORED_PATHS.stream().noneMatch(PROJECT.resolve(path)::startsWith))
                .map(path -> name(file) + ": " + path)))
                .as("paths in code font that do not exist").isEmpty();
    }

    @Test
    void versionsAreThoseOfTheBuild() {
        String hapi = group(read(PROJECT.resolve("pom.xml")), "<hapi-fhir.version>(.*?)</");
        String image = HapiServerIT.IMAGE.substring(HapiServerIT.IMAGE.indexOf(':') + 1);
        String validator = group(read(PROJECT.resolve(".github/workflows/build.yml")), "VALIDATOR_VERSION: (\\S+)");

        assertThat(current().flatMap(file -> Stream.of(others(file, HAPI, hapi), others(file, HAPI_IMAGE, image),
                others(file, VALIDATOR, validator)).flatMap(found -> found)))
                .as("versions other than HAPI %s, its image %s and the validator %s", hapi, image, validator).isEmpty();
    }

    /** A skill is loaded as a whole. What is needed only for some tasks is in a file of its own, which the skill links. */
    @Test
    void skillsAreShortAndLinkTheirReferences() {
        List<Path> skills = files(file -> file.startsWith(SKILLS) && file.endsWith("SKILL.md"));

        assertThat(skills).isNotEmpty().allSatisfy(skill -> {
            String text = read(skill);
            assertThat(text.length()).as("characters of " + name(skill)).isLessThanOrEqualTo(MOST_CHARACTERS_OF_A_SKILL);
            assertThat(text).as(name(skill)).startsWith("---\nname: " + skill.getParent().getFileName() + "\n");
        });
        assertThat(files(file -> file.startsWith(SKILLS) && !file.endsWith("SKILL.md"))).allSatisfy(reference -> {
            Path skill = SKILLS.resolve(SKILLS.relativize(reference).getName(0));
            assertThat(read(skill.resolve("SKILL.md"))).as("the link to " + name(reference))
                    .contains("](" + skill.relativize(reference) + ")");
        });
    }

    /** The files that say what holds now. */
    private static Stream<Path> current() {
        return markdown().stream().filter(file -> !WRITTEN_ONCE.contains(file.getFileName().toString())
                && !file.startsWith(PROJECT.resolve("docs/adr")));
    }

    private static List<Path> markdown() {
        List<Path> files = files(file -> file.toString().endsWith(".md"));
        assertThat(files).as("the documentation").hasSizeGreaterThan(50);
        return files;
    }

    private static Stream<String> code(Path file) {
        return CODE.matcher(withoutFences(read(file))).results().map(code -> code.group(1));
    }

    private static Stream<String> others(Path file, Pattern version, String expected) {
        return version.matcher(read(file)).results().filter(found -> !found.group(1).equals(expected))
                .map(found -> name(file) + ": " + found.group());
    }

    private static Stream<String> words(String text) {
        return Pattern.compile("\\w+").matcher(text).results().map(MatchResult::group);
    }

    /** The anchors GitHub gives the headings: small letters, no punctuation, blanks as hyphens, a number for a repeated one. */
    private static Set<String> anchors(Path file) {
        String text = read(file);
        Set<String> anchors = HTML_ANCHOR.matcher(text).results().map(a -> a.group(1)).collect(Collectors.toCollection(HashSet::new));
        Map<String, Integer> repeated = new HashMap<>();
        HEADING.matcher(withoutFences(text)).results().forEach(heading -> {
            String slug = heading.group(1).replaceAll("\\[([^]]*)]\\([^)]*\\)", "$1").toLowerCase(Locale.ROOT)
                    .replaceAll("[^\\p{L}\\p{N}_\\- ]", "").replace(' ', '-');
            int before = repeated.merge(slug, 1, Integer::sum) - 1;
            anchors.add(before == 0 ? slug : slug + "-" + before);
        });
        return anchors;
    }

    private static String withoutFences(String text) {
        return FENCE.matcher(text).replaceAll("");
    }

    private static String group(String text, String pattern) {
        Matcher matcher = Pattern.compile(pattern).matcher(text);
        assertThat(matcher.find()).as(pattern).isTrue();
        return matcher.group(1);
    }

    private static boolean isText(Path file) {
        return file.toString().matches(".*(?:\\.(?:java|ts|js|mjs|xml|ya?ml|json|ftl|css|html|sh|properties|imports)"
                + "|Dockerfile|/docker/[\\w-]+|LICENSE)");
    }

    private static String name(Path file) {
        return PROJECT.relativize(file).toString();
    }

    private static String read(Path file) {
        try {
            return Files.readString(file);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static List<Path> files(Predicate<Path> wanted) {
        List<Path> files = new ArrayList<>();
        try {
            Files.walkFileTree(PROJECT, new SimpleFileVisitor<>() {
                @Override
                public FileVisitResult preVisitDirectory(Path folder, BasicFileAttributes attributes) {
                    return IGNORED.contains(folder.getFileName().toString()) || IGNORED_PATHS.contains(folder)
                            ? FileVisitResult.SKIP_SUBTREE : FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) {
                    if (wanted.test(file)) {
                        files.add(file);
                    }
                    return FileVisitResult.CONTINUE;
                }
            });
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return files;
    }
}
