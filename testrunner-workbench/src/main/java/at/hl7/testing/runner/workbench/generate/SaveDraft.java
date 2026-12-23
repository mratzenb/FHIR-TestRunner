package at.hl7.testing.runner.workbench.generate;

import jakarta.annotation.Nonnull;
import jakarta.annotation.Nullable;

import java.util.List;
import java.util.Map;

/**
 * <em>Save to suite</em>: the whole result at once, after the author has seen the list of files and the state of each.
 *
 * @param names   the file name of each artifact, by artifact id, where the author chose another than the draft's; the names are
 *                checked by the rules of ADR-0031
 * @param replace the names of files of the suite that may be replaced; nothing is overwritten without a request that names the
 *                file
 */
public record SaveDraft(@Nullable Map<String, String> names, @Nullable List<String> replace) {

    public SaveDraft(@Nullable Map<String, String> names, @Nullable List<String> replace) {
        this.names = names == null ? Map.of() : Map.copyOf(names);
        this.replace = replace == null ? List.of() : List.copyOf(replace);
    }

    /** All names as the draft has them, nothing replaced. */
    @Nonnull
    public static SaveDraft asIs() {
        return new SaveDraft(null, null);
    }
}
