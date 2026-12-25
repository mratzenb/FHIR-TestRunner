package at.hl7.testing.runner.core.report;

/**
 * Text a report can hold. Messages quote what a server sent, which can be any character; XML 1.0 and HTML do not allow
 * some, not even escaped, and one of them makes the whole report unreadable.
 */
final class ReportText {

    private static final int REPLACEMENT = 0xFFFD;

    private ReportText() {
    }

    /** The message as a line of text that says whether it is a warning. */
    static String line(PhaseMessage message) {
        return line(message.text(), message.warning());
    }

    /** The message of an action that has one, as a line of text that says whether it is a warning. */
    static String line(ActionResult action) {
        return line(action.message(), action.warning());
    }

    private static String line(String text, boolean warning) {
        return warning ? "WARNING: " + text : text;
    }

    /**
     * {@code text} with every character replaced by U+FFFD that XML 1.0 does not allow: control characters except tab and
     * line breaks, surrogates without their other half, U+FFFE and U+FFFF. The control characters U+007F to U+009F are
     * replaced as well; XML discourages them and HTML does not allow them.
     */
    static String printable(String text) {
        return text.codePoints().allMatch(ReportText::isPrintable) ? text
                : text.codePoints().map(c -> isPrintable(c) ? c : REPLACEMENT)
                .collect(StringBuilder::new, StringBuilder::appendCodePoint, StringBuilder::append).toString();
    }

    private static boolean isPrintable(int c) {
        return c == '\n' || c == '\r' || c == '\t'
                || !Character.isISOControl(c) && Character.getType(c) != Character.SURROGATE && c != 0xFFFE && c != 0xFFFF;
    }
}
