package at.hl7.testing.runner.core.http;

import jakarta.annotation.Nonnull;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/** HTTP header fields: case-insensitive names, repeated fields kept apart, order kept. Immutable. */
public final class HttpHeaders {

    private static final String MASK = "***";
    /** An authentication scheme in front of the credentials, e.g. {@code Bearer} or {@code Basic}. */
    private static final Pattern SCHEME = Pattern.compile("^([A-Za-z][A-Za-z0-9-]*) \\S");

    private final Map<String, List<String>> fields;

    private HttpHeaders(Map<String, List<String>> fields) {
        this.fields = fields;
    }

    @Nonnull
    public static HttpHeaders empty() {
        return new HttpHeaders(Map.of());
    }

    @Nonnull
    public static HttpHeaders of(@Nonnull Map<String, List<String>> fields) {
        Map<String, List<String>> copy = new LinkedHashMap<>();
        fields.forEach((name, values) -> {
            if (name != null && !name.startsWith(":")) { // skip HTTP/2 pseudo headers
                copy.computeIfAbsent(name, n -> new ArrayList<>()).addAll(values);
            }
        });
        copy.replaceAll((name, values) -> List.copyOf(values));
        // not Map.copyOf, whose order changes with every start of the JVM
        return new HttpHeaders(Collections.unmodifiableMap(copy));
    }

    /** The first value of a field, compared case-insensitively. */
    @Nonnull
    public Optional<String> first(@Nonnull String name) {
        return all(name).stream().findFirst();
    }

    /** All values of a field, compared case-insensitively. */
    @Nonnull
    public List<String> all(@Nonnull String name) {
        List<String> values = new ArrayList<>();
        fields.forEach((field, v) -> {
            if (field.equalsIgnoreCase(name)) {
                values.addAll(v);
            }
        });
        return values;
    }

    /** All fields in the order they were given. */
    @Nonnull
    public Map<String, List<String>> asMap() {
        return fields;
    }

    /** A copy with {@code name} set to {@code value}, replacing other values of that field. */
    @Nonnull
    public HttpHeaders with(@Nonnull String name, @Nonnull String value) {
        Map<String, List<String>> copy = new LinkedHashMap<>();
        fields.forEach((field, v) -> {
            if (!field.equalsIgnoreCase(name)) {
                copy.put(field, v);
            }
        });
        copy.put(name, List.of(value));
        return of(copy);
    }

    public boolean contains(@Nonnull String name) {
        return fields.keySet().stream().anyMatch(field -> field.toLowerCase(Locale.ROOT).equals(name.toLowerCase(Locale.ROOT)));
    }

    /**
     * A copy that masks the values of these fields (names compared case-insensitively), so that headers can be shown or
     * written without credentials: {@code Bearer abc} becomes {@code Bearer ***}, any other value {@code ***}. The
     * authentication scheme stays visible. This is what the communication log writes and what an application shows.
     */
    @Nonnull
    public HttpHeaders redacted(@Nonnull Collection<String> names) {
        Set<String> masked = names.stream().map(name -> name.toLowerCase(Locale.ROOT)).collect(Collectors.toSet());
        if (masked.isEmpty()) {
            return this;
        }
        Map<String, List<String>> copy = new LinkedHashMap<>();
        fields.forEach((name, values) -> copy.put(name, masked.contains(name.toLowerCase(Locale.ROOT))
                ? values.stream().map(HttpHeaders::mask).toList() : values));
        return new HttpHeaders(Collections.unmodifiableMap(copy));
    }

    /** {@code Bearer abc} -> {@code Bearer ***}, anything else -> {@code ***}. */
    static String mask(String value) {
        Matcher scheme = SCHEME.matcher(value);
        return scheme.find() ? scheme.group(1) + " " + MASK : MASK;
    }
}
