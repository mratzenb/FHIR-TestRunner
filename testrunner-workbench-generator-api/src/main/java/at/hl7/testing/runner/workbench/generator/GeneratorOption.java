package at.hl7.testing.runner.workbench.generator;

import jakarta.annotation.Nonnull;
import jakarta.annotation.Nullable;

import java.util.List;

/**
 * An option a generator declares, so that a form can be drawn for a generator the front end has never seen
 * (ADR-0030, ADR-0037). Values travel as text, whatever the type.
 *
 * @param name          the name, letters and digits, as the key of {@link GenerationRequest#options()}
 * @param label         a short label for the form
 * @param description   what it does, one or two sentences
 * @param type          how it is entered
 * @param defaultValue  the value used when none is given, {@code null} for none
 * @param allowedValues the values a {@link OptionType#CHOICE} offers; empty for the other types
 * @param required      whether a value must be given (a default counts)
 */
public record GeneratorOption(@Nonnull String name, @Nonnull String label, @Nonnull String description,
                              @Nonnull OptionType type, @Nullable String defaultValue,
                              @Nonnull List<String> allowedValues, boolean required) {

    public GeneratorOption {
        allowedValues = List.copyOf(allowedValues);
    }

    /** How an option is entered. */
    public enum OptionType {
        /** A line of text. */
        STRING,
        /** Several lines of text, one value per line. */
        TEXT,
        /** {@code true} or {@code false}. */
        BOOLEAN,
        /** A whole number. */
        INTEGER,
        /** One of {@link GeneratorOption#allowedValues()}. */
        CHOICE
    }

    /** What is wrong with {@code value} for this option, {@code null} if it is acceptable. */
    @Nullable
    public String problem(@Nullable String value) {
        if (value == null || value.isEmpty()) {
            return required && defaultValue == null ? "The option '" + name + "' is required" : null;
        }
        return switch (type) {
            case BOOLEAN -> value.equals("true") || value.equals("false") ? null
                    : "The option '" + name + "' is true or false, not '" + value + "'";
            case INTEGER -> {
                try {
                    Long.parseLong(value.trim());
                    yield null;
                } catch (NumberFormatException e) {
                    yield "The option '" + name + "' is a whole number, not '" + value + "'";
                }
            }
            case CHOICE -> allowedValues.contains(value) ? null
                    : "The option '" + name + "' is one of " + allowedValues + ", not '" + value + "'";
            case STRING, TEXT -> null;
        };
    }
}
