package at.hl7.testing.runner.app;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Two rules for the sources of all modules that neither the compiler nor ArchUnit sees, because the class files do not
 * show them: a class is imported, not written with its full name, and an import is used.
 */
class SourceStyleTest {

    private static final Path PROJECT = Path.of("..");
    private static final Pattern IMPORT = Pattern.compile("^import (?:static )?([\\w.]+)\\.(\\w+);$", Pattern.MULTILINE);
    private static final Pattern HEADER = Pattern.compile("^(?:import|package) .*$", Pattern.MULTILINE);
    private static final Pattern FULL_NAME = Pattern.compile("(?<![\\w.])((?:[a-z]\\w*\\.){2,})([A-Z]\\w*)");
    /** The repeated groups are possessive ({@code *+}): otherwise the engine calls itself for every character of a text. */
    private static final Pattern COMMENT_OR_TEXT = Pattern.compile(
            "\"\"\"(?:\\\\.|\"(?!\"\")|[^\"\\\\])*+\"\"\"|\"(?:\\\\.|[^\"\\\\\\n])*+\"|'(?:\\\\.|[^'\\\\\\n])++'"
                    + "|/\\*.*?\\*/|//[^\\n]*",
            Pattern.DOTALL);

    @Test
    void classesAreImportedInsteadOfWrittenWithTheirFullName() {
        assertThat(sources().flatMap(source -> fullNames(source).map(name -> source.file() + ": " + name)))
                .as("full class names in the code; allowed only next to another class of the same name").isEmpty();
    }

    @Test
    void everyImportIsUsed() {
        assertThat(sources().flatMap(source -> unusedImports(source).map(name -> source.file() + ": " + name)))
                .as("unused imports").isEmpty();
    }

    @Test
    void theRulesFindWhatTheyAreFor() {
        Source source = new Source(Path.of("A.java"), """
                package a.b;
                import java.util.List;
                import java.util.Map;
                import x.y.Request;
                /** {@link Map}, java.util.Set */
                class A {
                    String text = "java.util.Set";
                    java.util.Locale locale; // java.util.Set
                    org.other.Request clash;
                }
                """);

        assertThat(fullNames(source)).containsExactly("java.util.Locale");
        assertThat(unusedImports(source)).as("Map is used in the documentation").containsExactly("java.util.List");
    }

    /** The stack of a thread is smaller on some machines (1 MB on Linux x64, 2 MB on ARM): the length must not matter. */
    @Test
    void aLongTextOrCommentDoesNotOverflowTheStack() {
        String filler = "java.util.Set \\n \"quoted\" ".repeat(20_000);
        Source source = new Source(Path.of("A.java"), "class A {\n    /* " + filler + " */\n    String a = \"\"\"\n" + filler
                + "\"\"\";\n    String b = \"" + "java.util.Set \\\" ".repeat(20_000) + "\";\n    java.util.Locale c;\n}\n");

        assertThat(fullNames(source)).containsExactly("java.util.Locale");
    }

    private record Source(Path file, String text) {

        /** Without package, imports, comments and texts. */
        String code() {
            return HEADER.matcher(COMMENT_OR_TEXT.matcher(text).replaceAll(" ")).replaceAll("");
        }
    }

    private static Stream<Source> sources() {
        List<Source> sources;
        try (Stream<Path> modules = Files.list(PROJECT)) {
            sources = modules.flatMap(module -> Stream.of("src/main/java", "src/test/java").map(module::resolve))
                    .filter(Files::isDirectory).flatMap(SourceStyleTest::javaFiles).toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        assertThat(sources).as("the sources of all modules").hasSizeGreaterThan(100);
        return sources.stream();
    }

    private static Stream<Source> javaFiles(Path folder) {
        try (Stream<Path> files = Files.walk(folder)) {
            return files.filter(file -> file.toString().endsWith(".java")).sorted().map(SourceStyleTest::read).toList()
                    .stream();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static Source read(Path file) {
        try {
            return new Source(PROJECT.relativize(file), Files.readString(file));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static Stream<String> fullNames(Source source) {
        String code = source.code();
        List<MatchResult> names = FULL_NAME.matcher(code).results().toList();
        return names.stream().filter(name -> !hasNamesake(source, code, names, name)).map(MatchResult::group).distinct();
    }

    /** Whether the short name means another class here: an imported one, one of the file or the package, or a second full name. */
    private static boolean hasNamesake(Source source, String code, List<MatchResult> names, MatchResult name) {
        String shortName = name.group(2);
        return IMPORT.matcher(source.text()).results().anyMatch(i -> i.group(2).equals(shortName)
                && !(i.group(1) + ".").equals(name.group(1)))
                || names.stream().anyMatch(n -> n.group(2).equals(shortName) && !n.group().equals(name.group()))
                || Pattern.compile("\\b(?:class|record|interface|enum) " + shortName + "\\b").matcher(code).find()
                || Files.exists(PROJECT.resolve(source.file()).resolveSibling(shortName + ".java"));
    }

    private static Stream<String> unusedImports(Source source) {
        String used = HEADER.matcher(source.text()).replaceAll("");
        List<String> words = Pattern.compile("\\w+").matcher(used).results().map(MatchResult::group).distinct()
                .toList();
        return IMPORT.matcher(source.text()).results().filter(i -> !words.contains(i.group(2)))
                .map(i -> i.group(1) + "." + i.group(2));
    }
}
