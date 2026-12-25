package at.hl7.testing.runner.workbench.run;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * A small YAML writer for the effective configuration of a run (ADR-0032): maps, lists, scalars and comments, in block style
 * with two spaces of indent. Every string is written double-quoted by the JSON rules – valid YAML, so a value such as
 * {@code ${FHIR_TOKEN}} or a path with a colon needs no thought –, which is also what keeps text of any origin from being read
 * as structure. Not a general YAML library: what it is given is a tree of {@link Map}, {@link List}, {@link String},
 * {@link Number}, {@link Boolean} and {@link Comment}.
 */
final class Yaml {

    /** A comment line; where it stands in a map or list is where it is written. */
    record Comment(String text) {
    }

    private static final ObjectMapper JSON = new ObjectMapper();
    // a key that starts with a letter is a string to YAML; 1 is a number (Spring's loader then fails on it), so it is quoted, and
    // so are the words that YAML 1.1 reads as a boolean or null
    private static final Pattern PLAIN_KEY = Pattern.compile("[A-Za-z_][A-Za-z0-9_.-]*");
    private static final Set<String> RESERVED = Set.of("y", "n", "yes", "no", "true", "false", "on", "off", "null");

    private Yaml() {
    }

    /** The map as a YAML document. Entries whose value is {@code null} are left out. */
    static String write(Map<String, Object> root) {
        List<String> lines = new ArrayList<>();
        map(root, 0, lines);
        return String.join("\n", lines) + "\n";
    }

    private static void map(Map<String, Object> map, int indent, List<String> lines) {
        String pad = " ".repeat(indent);
        for (Map.Entry<String, Object> entry : map.entrySet()) {
            Object value = entry.getValue();
            if (value == null) {
                continue;
            }
            if (value instanceof Comment comment) {
                comment(comment, pad, lines);
            } else if (value instanceof Map<?, ?> child) {
                if (child.isEmpty()) {
                    lines.add(pad + key(entry.getKey()) + ": {}");
                } else {
                    lines.add(pad + key(entry.getKey()) + ":");
                    map(cast(child), indent + 2, lines);
                }
            } else if (value instanceof List<?> list) {
                if (list.isEmpty()) {
                    lines.add(pad + key(entry.getKey()) + ": []");
                } else {
                    lines.add(pad + key(entry.getKey()) + ":");
                    list(list, indent + 2, lines);
                }
            } else {
                lines.add(pad + key(entry.getKey()) + ": " + scalar(value));
            }
        }
    }

    private static void list(List<?> list, int indent, List<String> lines) {
        String pad = " ".repeat(indent);
        for (Object item : list) {
            if (item == null) {
                continue;
            }
            if (item instanceof Comment comment) {
                comment(comment, pad, lines);
            } else if (item instanceof Map<?, ?> child) {
                List<String> inner = new ArrayList<>();
                map(cast(child), indent + 2, inner);
                if (inner.isEmpty()) {
                    lines.add(pad + "- {}");
                    continue;
                }
                lines.add(pad + "- " + inner.getFirst().substring(indent + 2));
                lines.addAll(inner.subList(1, inner.size()));
            } else {
                lines.add(pad + "- " + scalar(item));
            }
        }
    }

    private static void comment(Comment comment, String pad, List<String> lines) {
        for (String line : comment.text().split("\\R")) {
            lines.add(pad + "# " + line);
        }
    }

    private static String key(String key) {
        return PLAIN_KEY.matcher(key).matches() && !RESERVED.contains(key.toLowerCase(Locale.ROOT)) ? key
                : scalar(key);
    }

    private static String scalar(Object value) {
        if (value instanceof Number || value instanceof Boolean) {
            return value.toString();
        }
        try {
            return JSON.writeValueAsString(value.toString());
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> cast(Map<?, ?> map) {
        return (Map<String, Object>) map;
    }
}
