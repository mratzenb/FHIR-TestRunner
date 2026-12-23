package at.hl7.testing.runner.workbench.ig;

import jakarta.annotation.Nonnull;

import java.util.List;

/**
 * An IG entry resolved: the check and the profiles it defines.
 *
 * @param check    what resolving found
 * @param profiles the profiles it defines, in the order of their files
 */
public record IgView(@Nonnull IgCheck check, @Nonnull List<IgProfileView> profiles) {

    public IgView {
        profiles = List.copyOf(profiles);
    }
}
