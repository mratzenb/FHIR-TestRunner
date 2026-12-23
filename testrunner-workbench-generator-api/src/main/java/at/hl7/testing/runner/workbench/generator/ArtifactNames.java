package at.hl7.testing.runner.workbench.generator;

import jakarta.annotation.Nonnull;
import jakarta.annotation.Nullable;

import java.util.regex.Pattern;

/**
 * The rules for the name of a file the workbench writes (ADR-0031): a name a generator proposes is checked here **before**
 * it is shown and is never used as a path. A name has no folder part, nothing but letters, digits, {@code .}, {@code _} and
 * {@code -}, and ends in {@code .json} or {@code .xml}.
 */
public final class ArtifactNames {

    private static final int MAX = 120;
    private static final Pattern TEST_SCRIPT = Pattern.compile("TestScript-[A-Za-z0-9][A-Za-z0-9._-]*\\.(json|xml)");
    private static final Pattern FIXTURE = Pattern.compile("[A-Za-z][A-Za-z0-9]*-[A-Za-z0-9][A-Za-z0-9._-]*\\.(json|xml)");
    private static final Pattern ANY = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._-]*\\.(json|xml)");

    private ArtifactNames() {
    }

    /** Whether {@code name} may be the name of a new TestScript file: {@code TestScript-<name>.json|xml}. */
    public static boolean isTestScript(@Nullable String name) {
        return fits(name) && TEST_SCRIPT.matcher(name).matches() && !name.contains("..");
    }

    /** Whether {@code name} may be the name of a new fixture file: {@code <Name>-<rest>.json|xml}. */
    public static boolean isFixture(@Nullable String name) {
        return fits(name) && FIXTURE.matcher(name).matches() && !name.contains("..");
    }

    /** Whether {@code name} is a file name the workbench may read or replace: any {@code .json} or {@code .xml} without a folder. */
    public static boolean isFile(@Nullable String name) {
        return fits(name) && ANY.matcher(name).matches() && !name.contains("..");
    }

    /** Whether {@code name} is acceptable for an artifact of {@code kind}. */
    public static boolean isAcceptable(@Nonnull ArtifactKind kind, @Nullable String name) {
        return kind == ArtifactKind.TESTSCRIPT ? isTestScript(name) : isFixture(name);
    }

    /** The reason {@code name} is not acceptable for {@code kind}, {@code null} if it is. */
    @Nullable
    public static String problem(@Nonnull ArtifactKind kind, @Nullable String name) {
        if (isAcceptable(kind, name)) {
            return null;
        }
        return kind == ArtifactKind.TESTSCRIPT
                ? "'" + name + "' is no name for a TestScript file: TestScript-<name>.json or .xml, with letters, digits,"
                + " '.', '_' and '-' only"
                : "'" + name + "' is no name for a fixture file: <Type>-<id>.json or .xml, with letters, digits, '.', '_'"
                + " and '-' only";
    }

    private static boolean fits(String name) {
        return name != null && !name.isEmpty() && name.length() <= MAX;
    }
}
