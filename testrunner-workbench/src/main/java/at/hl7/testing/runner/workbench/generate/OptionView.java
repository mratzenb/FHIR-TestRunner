package at.hl7.testing.runner.workbench.generate;

import jakarta.annotation.Nonnull;
import jakarta.annotation.Nullable;

import java.util.List;

/**
 * An option a generator declares, so that a form can be drawn for a generator the front end has never seen (ADR-0030).
 *
 * @param name          the key of the option
 * @param label         a short label
 * @param description   what it does
 * @param type          {@code string}, {@code text} (one value per line), {@code boolean}, {@code integer} or {@code choice}
 * @param defaultValue  the value used when none is given
 * @param allowedValues the values of a {@code choice}
 * @param required      whether a value must be given
 */
public record OptionView(@Nonnull String name, @Nonnull String label, @Nonnull String description, @Nonnull String type,
                         @Nullable String defaultValue, @Nonnull List<String> allowedValues, boolean required) {

    public OptionView {
        allowedValues = List.copyOf(allowedValues);
    }
}
