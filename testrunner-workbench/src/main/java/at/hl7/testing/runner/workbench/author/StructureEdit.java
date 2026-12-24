package at.hl7.testing.runner.workbench.author;

import jakarta.annotation.Nonnull;
import jakarta.annotation.Nullable;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * One edit of a TestScript, addressed by the <b>path of an element</b> – never through the runner's model, so what the runner
 * ignores stays in the file (ADR-0033, ADR-0034). The paths are those the description gives: {@code setup}, {@code teardown},
 * {@code test[1]} for the parts and {@code test[1].action[2]}, {@code setup.action[0]} for an action.
 *
 * <ul>
 *   <li>{@code set} – {@code path} an action or a test, {@code name} the element, {@code value} its value (empty clears it);</li>
 *   <li>{@code clear} – the same, without a value;</li>
 *   <li>{@code add-action} – {@code path} the part, {@code kind} {@code operation} or {@code assert}, {@code fields} what it starts
 *       with, {@code index} where (the end if absent);</li>
 *   <li>{@code remove-action}, {@code move-action} – {@code path} the action, {@code index} where it goes;</li>
 *   <li>{@code add-test} – {@code name}, {@code index}; {@code remove-test}, {@code move-test} – {@code path} the test.</li>
 * </ul>
 *
 * @param op     what to do
 * @param path   what to do it to
 * @param name   the element to set, or the name of a new test
 * @param value  the new value as text: {@code true}/{@code false} for a boolean, digits for an integer
 * @param kind   {@code operation} or {@code assert}, for {@code add-action}
 * @param index  where an action or a test goes, counted from 0
 * @param fields the elements a new action starts with, by name
 */
public record StructureEdit(@Nonnull String op, @Nullable String path, @Nullable String name, @Nullable String value,
                            @Nullable String kind, @Nullable Integer index, @Nonnull Map<String, String> fields) {

    public StructureEdit(@Nonnull String op, @Nullable String path, @Nullable String name, @Nullable String value,
                         @Nullable String kind, @Nullable Integer index, @Nullable Map<String, String> fields) {
        this.op = op;
        this.path = path;
        this.name = name;
        this.value = value;
        this.kind = kind;
        this.index = index;
        this.fields = fields == null ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(fields));
    }

    /** {@code set}: the element {@code name} of the action or test at {@code path}. */
    @Nonnull
    public static StructureEdit set(@Nonnull String path, @Nonnull String name, @Nonnull String value) {
        return new StructureEdit("set", path, name, value, null, null, null);
    }

    /** {@code clear}. */
    @Nonnull
    public static StructureEdit clear(@Nonnull String path, @Nonnull String name) {
        return new StructureEdit("clear", path, name, null, null, null, null);
    }

    /** {@code add-action} at the end of the part. */
    @Nonnull
    public static StructureEdit addAction(@Nonnull String part, @Nonnull String kind, @Nonnull Map<String, String> fields) {
        return new StructureEdit("add-action", part, null, null, kind, null, fields);
    }

    /** {@code remove-action}. */
    @Nonnull
    public static StructureEdit removeAction(@Nonnull String path) {
        return new StructureEdit("remove-action", path, null, null, null, null, null);
    }

    /** {@code move-action}. */
    @Nonnull
    public static StructureEdit moveAction(@Nonnull String path, int index) {
        return new StructureEdit("move-action", path, null, null, null, index, null);
    }

    /** {@code add-test} at the end. */
    @Nonnull
    public static StructureEdit addTest(@Nonnull String name) {
        return new StructureEdit("add-test", null, name, null, null, null, null);
    }

    /** {@code remove-test}. */
    @Nonnull
    public static StructureEdit removeTest(@Nonnull String path) {
        return new StructureEdit("remove-test", path, null, null, null, null, null);
    }

    /** {@code move-test}. */
    @Nonnull
    public static StructureEdit moveTest(@Nonnull String path, int index) {
        return new StructureEdit("move-test", path, null, null, null, index, null);
    }
}
