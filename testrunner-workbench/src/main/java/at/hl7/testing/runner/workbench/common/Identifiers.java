package at.hl7.testing.runner.workbench.common;

import jakarta.annotation.Nonnull;
import jakarta.annotation.Nullable;

import java.util.Arrays;
import java.util.Collection;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/** The ids of servers, IG entries and suites: they are in URLs and in files, so they are plain. */
public final class Identifiers {

    private static final Pattern VALID = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._-]{0,63}");

    private Identifiers() {
    }

    /** Whether {@code id} is a plain id: letters, digits, {@code .}, {@code _} and {@code -}, up to 64 characters. */
    public static boolean isValid(@Nullable String id) {
        return id != null && VALID.matcher(id).matches();
    }

    /**
     * Why {@code id} is no plain id; empty if it is one.
     *
     * @param what what the author calls it, e.g. {@code id} or {@code name}
     */
    @Nonnull
    public static Optional<String> problem(@Nonnull String what, @Nullable String id) {
        return isValid(id) ? Optional.empty()
                : Optional.of("The " + what + " must be letters, digits, '.', '_' and '-' (at most 64 characters)");
    }

    /** An id made from a name: lower case, everything else a {@code -}. */
    @Nonnull
    public static String slug(@Nonnull String name) {
        String slug = name.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9._]+", "-").replaceAll("^[-._]+|[-._]+$", "");
        if (slug.length() > 60) {
            slug = slug.substring(0, 60).replaceAll("[-._]+$", "");
        }
        return slug.isEmpty() ? "entry" : slug;
    }

    /** {@code patient-create} as {@code PatientCreate}, for the {@code name} of a resource. */
    @Nonnull
    public static String pascalCase(@Nonnull String slug) {
        return Arrays.stream(slug.split("-")).filter(part -> !part.isEmpty())
                .map(part -> Character.toUpperCase(part.charAt(0)) + part.substring(1)).collect(Collectors.joining());
    }

    /** {@code base}, or {@code base-2}, {@code base-3}, … – the first that is not in {@code taken}. */
    @Nonnull
    public static String unique(@Nonnull String base, @Nonnull Collection<String> taken) {
        String candidate = base;
        for (int n = 2; taken.contains(candidate); n++) {
            candidate = base + "-" + n;
        }
        return candidate;
    }
}
