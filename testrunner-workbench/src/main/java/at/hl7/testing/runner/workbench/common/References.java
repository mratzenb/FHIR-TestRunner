package at.hl7.testing.runner.workbench.common;

import jakarta.annotation.Nonnull;
import jakarta.annotation.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * References to environment variables, the way credentials are kept (ADR-0032): {@code ${FHIR_TOKEN}}. Nothing secret
 * is written to the workspace; a reference is resolved when a request is sent, and a value is never part of a message.
 */
public final class References {

    private static final Pattern REFERENCE = Pattern.compile("\\$\\{([A-Za-z_][A-Za-z0-9_]*)}");
    /** What may stand for a credential: an optional authentication scheme and one reference. */
    private static final Pattern CREDENTIAL = Pattern.compile("([A-Za-z][A-Za-z0-9-]* )?\\$\\{[A-Za-z_][A-Za-z0-9_]*}");

    private References() {
    }

    /** The names of the environment variables a value refers to, in order. */
    @Nonnull
    public static List<String> names(@Nonnull String value) {
        Matcher matcher = REFERENCE.matcher(value);
        List<String> names = new ArrayList<>();
        while (matcher.find()) {
            names.add(matcher.group(1));
        }
        return names;
    }

    /** Whether the whole value is one reference, e.g. {@code ${FHIR_CLIENT_SECRET}}. */
    public static boolean isReference(@Nonnull String value) {
        return value.matches("\\$\\{[A-Za-z_][A-Za-z0-9_]*}");
    }

    /**
     * Whether a value is acceptable for a header or field that carries credentials: a reference, optionally behind an
     * authentication scheme ({@code Bearer ${FHIR_TOKEN}}) – never a value.
     */
    public static boolean isCredential(@Nonnull String value) {
        return CREDENTIAL.matcher(value).matches();
    }

    /**
     * Replaces the references in {@code value} with the values of the environment variables. A variable that is not set
     * (or empty) stays as it is in the result and its name is added to {@code missing}.
     *
     * @param environment gives the value of a variable, {@code null} if it is not set
     */
    @Nonnull
    public static String resolve(@Nonnull String value, @Nonnull Function<String, String> environment,
                                 @Nonnull Set<String> missing) {
        Matcher matcher = REFERENCE.matcher(value);
        StringBuilder resolved = new StringBuilder();
        while (matcher.find()) {
            String name = matcher.group(1);
            String found = environment.apply(name);
            if (found == null || found.isEmpty()) {
                missing.add(name);
                matcher.appendReplacement(resolved, Matcher.quoteReplacement(matcher.group()));
            } else {
                matcher.appendReplacement(resolved, Matcher.quoteReplacement(found));
            }
        }
        matcher.appendTail(resolved);
        return resolved.toString();
    }

    /** {@code resolve} for a value that may be absent. */
    @Nullable
    public static String resolveOrNull(@Nullable String value, @Nonnull Function<String, String> environment,
                                       @Nonnull Set<String> missing) {
        return value == null ? null : resolve(value, environment, missing);
    }
}
