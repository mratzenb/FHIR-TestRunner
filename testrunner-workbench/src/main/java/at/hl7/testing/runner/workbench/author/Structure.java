package at.hl7.testing.runner.workbench.author;

import jakarta.annotation.Nonnull;
import jakarta.annotation.Nullable;

import java.util.List;

/**
 * A TestScript described by its parts, for a form to be drawn from (ADR-0034, ADR-0028 P4): the setup, each test and the teardown with
 * their operations and assertions, each addressed by the path of its element. Only JSON is described: a TestScript in XML, or text
 * that is not JSON, is {@code editable = false} with the reason, and the text editor is where it is changed.
 *
 * @param version    the FHIR version the TestScript is edited as: the suite's pin, else the one it reads as, else R4
 * @param format     {@code json} or {@code xml}
 * @param text       the TestScript text – after the edits that were asked for
 * @param editable   whether the parts below are a description of the text
 * @param reason     why it is not editable, {@code null} if it is
 * @param sections   setup, the tests, teardown
 * @param ids        the ids an action can refer to by {@code sourceId}, {@code targetId}, …: fixtures and the {@code responseId} and
 *                   {@code requestId} of operations
 * @param profileIds the ids {@code validateProfileId} can name
 */
public record Structure(@Nonnull String version, @Nonnull String format, @Nonnull String text, boolean editable,
                        @Nullable String reason, @Nonnull List<StructurePart> sections, @Nonnull List<String> ids,
                        @Nonnull List<String> profileIds) {

    public Structure {
        sections = List.copyOf(sections);
        ids = List.copyOf(ids);
        profileIds = List.copyOf(profileIds);
    }
}
