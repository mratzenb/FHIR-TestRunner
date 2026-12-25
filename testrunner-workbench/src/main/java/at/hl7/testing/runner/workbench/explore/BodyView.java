package at.hl7.testing.runner.workbench.explore;

import at.hl7.testing.runner.core.model.Body;
import jakarta.annotation.Nonnull;
import jakarta.annotation.Nullable;

import java.util.Locale;

/**
 * A body as the API shows it: text as a JSON string – never markup, the front end puts it into the page as text
 * (ADR-0031) – and a body that is no text by its size only.
 *
 * @param format    {@code json}, {@code xml} or {@code other}; {@code none} if there is no content
 * @param length    the size in bytes
 * @param text      whether the body is text
 * @param content   the text, cut at a limit; none for a body that is no text, or none at all
 * @param truncated whether {@code content} is cut; the evaluation works on the whole body
 */
public record BodyView(@Nonnull String format, int length, boolean text, @Nullable String content,
                       boolean truncated) {

    static BodyView of(@Nullable Body body, int limit) {
        if (body == null || body.length() == 0) {
            return new BodyView("none", 0, true, "", false);
        }
        String format = body.format().name().toLowerCase(Locale.ROOT);
        if (!body.isText()) {
            return new BodyView(format, body.length(), false, null, false);
        }
        String text = body.text();
        boolean cut = text.length() > limit;
        return new BodyView(format, body.length(), true, cut ? text.substring(0, limit) : text, cut);
    }
}
