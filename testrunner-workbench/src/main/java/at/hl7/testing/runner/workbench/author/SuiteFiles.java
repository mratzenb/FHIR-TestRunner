package at.hl7.testing.runner.workbench.author;

import at.hl7.testing.runner.workbench.common.WorkbenchException;
import at.hl7.testing.runner.workbench.generator.ArtifactNames;
import at.hl7.testing.runner.workbench.suite.SuiteFolders;
import at.hl7.testing.runner.workbench.workspace.Workspace;
import jakarta.annotation.Nonnull;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * The files of a suite's folders, read and written under the rules of ADR-0031: only the files directly in the folder, only
 * {@code .json} and {@code .xml}, no link followed, nothing written outside the workspace, and an existing file replaced only
 * when the caller says so. A name is never a path: it is checked before anything is touched. Writes are atomic (a temporary file
 * that replaces the target).
 */
public final class SuiteFiles {

    /** The most characters of a file the workbench reads or writes. */
    public static final int MAX_CHARACTERS = 5_000_000;

    private final Workspace workspace;

    public SuiteFiles(@Nonnull Workspace workspace) {
        this.workspace = workspace;
    }

    /**
     * A file of a folder.
     *
     * @param name     the file name
     * @param size     its size in bytes
     * @param modified when it was last written
     */
    public record Info(@Nonnull String name, long size, @Nonnull Instant modified) {
    }

    /**
     * Holds a name a request gives for an existing file to the rules, before it is used.
     *
     * @throws WorkbenchException {@code validation} if it is no file name of a suite
     */
    static void requireFileName(String file) {
        if (!ArtifactNames.isFile(file)) {
            throw WorkbenchException.invalid("'" + file + "' is no file name of the suite: no folder, letters, digits,"
                    + " '.', '_' and '-', ending in .json or .xml");
        }
    }

    /** The {@code .json} and {@code .xml} files directly in the folder, by name; none if the folder does not exist. */
    @Nonnull
    public List<Info> list(@Nonnull Path folder) {
        if (!Files.isDirectory(folder)) {
            return List.of();
        }
        try (Stream<Path> files = Files.list(folder)) {
            return files.filter(f -> Files.isRegularFile(f, LinkOption.NOFOLLOW_LINKS)).filter(f -> {
                String name = f.getFileName().toString().toLowerCase(Locale.ROOT);
                return name.endsWith(".json") || name.endsWith(".xml");
            }).sorted().map(this::info).toList();
        } catch (IOException e) {
            throw WorkbenchException.withCause(WorkbenchException.Kind.WORKSPACE_INVALID, "The folder " + folder
                    + " cannot be listed: " + e.getMessage(), e);
        }
    }

    /** What is known of the file {@code name} of the folder, if there is such a file. */
    @Nonnull
    public Optional<Info> info(@Nonnull Path folder, @Nonnull String name) {
        Path file = folder.resolve(name);
        return Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS) ? Optional.of(info(file)) : Optional.empty();
    }

    /** The text of the file {@code name}, if there is such a file. */
    @Nonnull
    public Optional<String> read(@Nonnull Path folder, @Nonnull String name) {
        Path file = folder.resolve(name);
        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
            return Optional.empty();
        }
        try {
            if (Files.size(file) > MAX_CHARACTERS * 4L) {
                throw WorkbenchException.invalid("The file " + name + " is larger than the workbench reads ("
                        + MAX_CHARACTERS + " characters)");
            }
            String text = Files.readString(file, StandardCharsets.UTF_8);
            if (text.length() > MAX_CHARACTERS) {
                throw WorkbenchException.invalid("The file " + name + " is larger than the workbench reads ("
                        + MAX_CHARACTERS + " characters)");
            }
            return Optional.of(text);
        } catch (IOException e) {
            throw WorkbenchException.invalid("The file " + name + " cannot be read: " + e.getMessage());
        }
    }

    /**
     * Reads a JSON or XML file of the workspace, by a path below it: for importing. The path is held to the rule of every path
     * the workbench is given – relative, below the workspace, through no link that leads out (ADR-0031).
     *
     * @throws WorkbenchException {@code path-outside-workspace}, {@code not-found} if there is no such file, {@code validation}
     *                            if it is not a {@code .json} or {@code .xml} file or is too large
     */
    @Nonnull
    public ImportedFile readInWorkspace(@Nonnull String relative) {
        Path file = workspace.resolveInside(relative);
        String name = file.getFileName() == null ? "" : file.getFileName().toString();
        String lower = name.toLowerCase(Locale.ROOT);
        if (!lower.endsWith(".json") && !lower.endsWith(".xml")) {
            throw WorkbenchException.invalid("Only a .json or .xml file can be imported, not '" + name + "'");
        }
        String text = read(file.getParent(), name).orElseThrow(() -> WorkbenchException.notFound("file in the workspace",
                relative));
        return new ImportedFile(workspace.store(file), name, lower.endsWith(".xml") ? "xml" : "json", text);
    }

    /**
     * Writes the file {@code name} in {@code folder}, which is one of the suite's.
     *
     * @param replace whether an existing file may be replaced: only a request that names the file says so
     * @throws WorkbenchException {@code path-outside-workspace} if the suite is outside the workspace or the path goes
     *                            through a link out of it, {@code conflict} if the file exists and {@code replace} is not
     *                            set, {@code validation} if the text is too large
     */
    public void write(@Nonnull SuiteFolders suite, @Nonnull Path folder, @Nonnull String name, @Nonnull String text,
                      boolean replace) {
        Path target = writable(suite, folder, name);
        if (text.length() > MAX_CHARACTERS) {
            throw WorkbenchException.invalid("The text has " + text.length() + " characters, more than the workbench"
                    + " writes (" + MAX_CHARACTERS + ")");
        }
        boolean exists = Files.exists(target, LinkOption.NOFOLLOW_LINKS);
        if (exists && Files.isSymbolicLink(target)) {
            throw WorkbenchException.of(WorkbenchException.Kind.PATH_OUTSIDE_WORKSPACE, "The file " + name
                    + " is a link; the workbench does not write through links");
        }
        if (exists && !replace) {
            throw WorkbenchException.conflict("There is a file " + name + " in the suite '" + suite.name()
                    + "' already; it is replaced only by a request that names it");
        }
        try {
            Files.createDirectories(folder);
            Path temporary = Files.createTempFile(folder, ".workbench-", ".tmp");
            try {
                Files.writeString(temporary, text, StandardCharsets.UTF_8);
                Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } finally {
                Files.deleteIfExists(temporary);
            }
        } catch (IOException e) {
            throw WorkbenchException.withCause(WorkbenchException.Kind.WORKSPACE_INVALID, "The file " + name
                    + " cannot be written: " + e.getMessage(), e);
        }
    }

    /**
     * Deletes the file {@code name} of {@code folder}.
     *
     * @return whether there was such a file
     */
    public boolean delete(@Nonnull SuiteFolders suite, @Nonnull Path folder, @Nonnull String name) {
        Path target = writable(suite, folder, name);
        try {
            return Files.isRegularFile(target, LinkOption.NOFOLLOW_LINKS) && Files.deleteIfExists(target);
        } catch (IOException e) {
            throw WorkbenchException.withCause(WorkbenchException.Kind.WORKSPACE_INVALID, "The file " + name
                    + " cannot be deleted: " + e.getMessage(), e);
        }
    }

    /**
     * Says at once that a suite cannot be written to, before the author is made to fix anything: the workbench writes only below
     * the workspace.
     *
     * @throws WorkbenchException {@code path-outside-workspace}
     */
    public void requireWritable(@Nonnull SuiteFolders suite) {
        if (!suite.writable()) {
            throw WorkbenchException.of(WorkbenchException.Kind.PATH_OUTSIDE_WORKSPACE, "The suite '" + suite.name()
                    + "' is outside the workspace, and the workbench writes only below it (ADR-0031). Move the suite below"
                    + " the workspace, or start the workbench with a workspace that contains it");
        }
    }

    /** The path of a file the workbench may write: the suite is below the workspace and no link leads out of it. */
    private Path writable(SuiteFolders suite, Path folder, String name) {
        requireWritable(suite);
        return workspace.resolveInside(workspace.store(folder.resolve(name)));
    }

    private Info info(Path file) {
        try {
            return new Info(file.getFileName().toString(), Files.size(file), Files.getLastModifiedTime(file).toInstant());
        } catch (IOException e) {
            return new Info(file.getFileName().toString(), 0, Instant.EPOCH);
        }
    }
}
