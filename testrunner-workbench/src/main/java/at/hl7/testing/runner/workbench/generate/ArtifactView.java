package at.hl7.testing.runner.workbench.generate;

import at.hl7.testing.runner.workbench.author.CheckedTestScript;
import at.hl7.testing.runner.workbench.author.FixtureCheck;
import at.hl7.testing.runner.workbench.validate.ValidationView;
import jakarta.annotation.Nonnull;
import jakarta.annotation.Nullable;

import java.util.List;

/**
 * A file-to-be of a draft, with the state it is in for the gates every artifact passes before it enters a suite (ADR-0034,
 * ADR-0037): read, check, validate and profiles for a TestScript; resource, validity against its claimed profiles and the
 * expectation for a fixture. The content is the text as it was produced.
 *
 * @param id          the id within the draft
 * @param kind        {@code testscript} or {@code fixture}
 * @param name        the file name it will be written under; checked by the rules of ADR-0031 and never used as a path
 * @param nameNote    why the name is not the one the generator proposed
 * @param version     the FHIR version of the content
 * @param format      {@code json} or {@code xml}
 * @param content     the text
 * @param expectation for a fixture: {@code valid} or {@code invalid} (meant to be)
 * @param reason      why a fixture is meant to be invalid
 * @param notes       what the generator skipped, assumed or invented about it
 * @param exists      whether a file of that name is in the suite already
 * @param check       for a TestScript: read, check and profile coverage; its fixtures are looked for among the draft's
 *                    artifacts first, then in the suite
 * @param validation  for a TestScript: validation against the base specification, if it was asked for
 * @param fixture     for a fixture: what is known about it
 * @param savable     whether it passes the gates: a TestScript that reads and checks and is not invalid, a fixture that is a
 *                    resource and not invalid unless meant to be
 * @param reasons     why it is not savable
 */
public record ArtifactView(@Nonnull String id, @Nonnull String kind, @Nonnull String name, @Nullable String nameNote,
                           @Nonnull String version, @Nonnull String format, @Nonnull String content,
                           @Nonnull String expectation, @Nullable String reason, @Nonnull List<String> notes,
                           boolean exists, @Nullable CheckedTestScript check, @Nullable ValidationView validation,
                           @Nullable FixtureCheck fixture, boolean savable, @Nonnull List<String> reasons) {

    public ArtifactView {
        notes = List.copyOf(notes);
        reasons = List.copyOf(reasons);
    }
}
