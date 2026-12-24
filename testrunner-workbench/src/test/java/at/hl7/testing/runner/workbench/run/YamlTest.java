package at.hl7.testing.runner.workbench.run;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The small YAML writer of the effective configuration (ADR-0032): text of any origin is a quoted scalar and never structure, and
 * a comment is only ever a comment.
 */
class YamlTest {

    @Test
    void mapsListsAndScalarsAreWrittenInBlockStyle() {
        Map<String, Object> root = new LinkedHashMap<>();
        Map<String, Object> inner = new LinkedHashMap<>();
        inner.put("name", "s1");
        inner.put("parallelism", 2);
        inner.put("fail-fast", true);
        inner.put("absent", null);
        inner.put("empty-map", Map.of());
        inner.put("empty-list", List.of());
        inner.put("igs", List.of("a#1", "b#2"));
        root.put("testrunner", Map.of("suites", List.of(inner)));

        assertThat(Yaml.write(root)).isEqualTo("""
                testrunner:
                  suites:
                    - name: "s1"
                      parallelism: 2
                      fail-fast: true
                      empty-map: {}
                      empty-list: []
                      igs:
                        - "a#1"
                        - "b#2"
                """);
    }

    @Test
    void aValueThatLooksLikeYamlIsAStringAndAKeyThatIsNoNameOrIsANumberOrAYamlWordIsQuoted() {
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("headers", new LinkedHashMap<>(Map.of("X-Api-Key", "${KEY}")));
        Map<String, Object> odd = new LinkedHashMap<>();
        odd.put("a: b", "- c\nd: e # f");
        odd.put("true", "true");
        odd.put("2", "two");
        odd.put("quote", "say \"hi\" \\ done");
        root.put("odd", odd);

        String yaml = Yaml.write(root);

        assertThat(yaml).contains("X-Api-Key: \"${KEY}\"", "\"a: b\": \"- c\\nd: e # f\"", "\"true\": \"true\"",
                "\"2\": \"two\"", "quote: \"say \\\"hi\\\" \\\\ done\"");
        assertThat(yaml.lines()).as("nothing a value says is a line of its own").hasSize(7);
    }

    @Test
    void aCommentIsOneOrMoreCommentLinesWhateverItsTextHolds() {
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("#1", new Yaml.Comment("one\nsecret: injected"));
        List<Object> items = new ArrayList<>();
        items.add(new Yaml.Comment("why"));
        items.add("x");
        root.put("list", items);

        assertThat(Yaml.write(root)).isEqualTo("""
                # one
                # secret: injected
                list:
                  # why
                  - "x"
                """);
    }
}
