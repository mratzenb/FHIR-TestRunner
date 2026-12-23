package at.hl7.testing.runner.workbench.workspace;

import at.hl7.testing.runner.workbench.common.WorkbenchException;
import jakarta.annotation.Nonnull;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;

/**
 * The folder the workbench works in (ADR-0032): where {@code .workbench/workbench.yml} and the communication log of the
 * explorer are, and below which the workbench writes anything a person names (ADR-0031).
 *
 * <p>A path that is written must stay below the workspace, links included; {@link #resolveInside} is the one place
 * that decides. Reading a folder outside, as an IG folder that a person entered, is {@link #locate}.
 */
public final class Workspace {

    /** The folder of the workbench's own files below the workspace root. */
    public static final String FOLDER = ".workbench";
    /** The one file the workbench owns. */
    public static final String FILE = "workbench.yml";

    private final Path root;

    /** @param root the workspace folder; it is created if it does not exist */
    public Workspace(@Nonnull Path root) {
        try {
            Files.createDirectories(root);
            this.root = root.toRealPath();
        } catch (IOException e) {
            throw new IllegalArgumentException("The workspace " + root + " cannot be used: " + e.getMessage(), e);
        }
    }

    /** The workspace folder, with links resolved. */
    @Nonnull
    public Path root() {
        return root;
    }

    /** {@code <workspace>/.workbench}. */
    @Nonnull
    public Path folder() {
        return root.resolve(FOLDER);
    }

    /** {@code <workspace>/.workbench/workbench.yml}. */
    @Nonnull
    public Path file() {
        return folder().resolve(FILE);
    }

    /**
     * A path below the workspace, for anything that is written: relative, normalised, not leaving the workspace and
     * not through a link that leads out of it.
     *
     * @throws WorkbenchException of kind {@code path-outside-workspace} for an absolute path, one with {@code ..} that
     *                            leaves the workspace, or one that goes through a link out of it
     */
    @Nonnull
    public Path resolveInside(@Nonnull String relative) {
        Path path;
        try {
            path = Path.of(relative);
        } catch (InvalidPathException e) {
            throw WorkbenchException.of(WorkbenchException.Kind.PATH_OUTSIDE_WORKSPACE, "'" + relative
                    + "' is not a path");
        }
        if (path.isAbsolute()) {
            throw outside(relative);
        }
        Path resolved = root.resolve(path).normalize();
        if (!resolved.startsWith(root)) {
            throw outside(relative);
        }
        // the deepest part that exists decides: a link in it may lead out of the workspace
        Path existing = resolved;
        while (existing != null && !Files.exists(existing)) {
            existing = existing.getParent();
        }
        try {
            if (existing != null && !existing.toRealPath().startsWith(root)) {
                throw outside(relative);
            }
        } catch (IOException e) {
            throw outside(relative);
        }
        return resolved;
    }

    /**
     * Where a folder or file is that a person entered: a relative path is taken inside the workspace
     * ({@link #resolveInside}), an absolute one as it is – for reading only, such as the folder of an IG.
     */
    @Nonnull
    public Path locate(@Nonnull String stored) {
        try {
            Path path = Path.of(stored);
            return path.isAbsolute() ? path.normalize() : resolveInside(stored);
        } catch (InvalidPathException e) {
            throw WorkbenchException.invalid("'" + stored + "' is not a path");
        }
    }

    /** How a path is stored: relative to the workspace with {@code /} where it is inside, else absolute. */
    @Nonnull
    public String store(@Nonnull Path path) {
        Path absolute = path.toAbsolutePath().normalize();
        if (absolute.startsWith(root) && !absolute.equals(root)) {
            return root.relativize(absolute).toString().replace('\\', '/');
        }
        return absolute.equals(root) ? "." : absolute.toString();
    }

    private static WorkbenchException outside(String relative) {
        return WorkbenchException.of(WorkbenchException.Kind.PATH_OUTSIDE_WORKSPACE, "'" + relative
                + "' is not a path below the workspace");
    }
}
