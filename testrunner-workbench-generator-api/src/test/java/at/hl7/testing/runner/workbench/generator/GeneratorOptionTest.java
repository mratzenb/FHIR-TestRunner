package at.hl7.testing.runner.workbench.generator;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** What an option accepts: the form is drawn from it, and the workbench checks a request against it. */
class GeneratorOptionTest {

    private static GeneratorOption option(GeneratorOption.OptionType type, String defaultValue, boolean required,
                                          String... allowed) {
        return new GeneratorOption("o", "O", "an option", type, defaultValue, List.of(allowed), required);
    }

    @Test
    void aBooleanIsTrueOrFalse() {
        GeneratorOption flag = option(GeneratorOption.OptionType.BOOLEAN, "false", false);

        assertThat(flag.problem("true")).isNull();
        assertThat(flag.problem("yes")).contains("true or false");
    }

    @Test
    void anIntegerIsAWholeNumber() {
        GeneratorOption number = option(GeneratorOption.OptionType.INTEGER, "1", false);

        assertThat(number.problem("12")).isNull();
        assertThat(number.problem("1.5")).contains("whole number");
    }

    @Test
    void aChoiceIsOneOfTheAllowedValues() {
        GeneratorOption choice = option(GeneratorOption.OptionType.CHOICE, "a", false, "a", "b");

        assertThat(choice.problem("b")).isNull();
        assertThat(choice.problem("c")).contains("[a, b]");
    }

    @Test
    void aRequiredOptionWithoutADefaultNeedsAValue() {
        assertThat(option(GeneratorOption.OptionType.STRING, null, true).problem("")).contains("required");
        assertThat(option(GeneratorOption.OptionType.STRING, "x", true).problem(null)).isNull();
    }
}
