package at.hl7.testing.runner.workbench.workspace;

import at.hl7.testing.runner.workbench.common.WorkbenchException;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import com.fasterxml.jackson.dataformat.yaml.YAMLGenerator;
import jakarta.annotation.Nonnull;
import jakarta.annotation.Nullable;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Function;

/**
 * The one file the workbench owns, {@code <workspace>/.workbench/workbench.yml} (ADR-0032): plain YAML that is meant
 * to be read and committed or ignored. It is read afresh for every operation – the file is the truth, a person may have
 * edited it – and written atomically, by a temporary file that replaces it.
 *
 * <p>A section the workbench does not know (written by a later version) is kept as it is. What is written is what the
 * workbench's records hold: comments and fields it does not know of in an entry are not kept, which is why the file is
 * the workbench's and a configuration file a person wrote is never rewritten.
 *
 * <p>Thread-safe: operations are serialised.
 */
public final class WorkbenchStore {

    /** The sections the workbench writes first, in this order. */
    private static final List<String> ORDER = List.of(Section.SERVERS.key(), Section.IGS.key(), Section.SUITES.key(),
            Section.VALIDATORS.key(), Section.FIXTURES.key());

    private static final ObjectMapper YAML = new ObjectMapper(new YAMLFactory()
            .disable(YAMLGenerator.Feature.WRITE_DOC_START_MARKER)
            .enable(YAMLGenerator.Feature.MINIMIZE_QUOTES)
            .enable(YAMLGenerator.Feature.INDENT_ARRAYS_WITH_INDICATOR))
            .setDefaultPropertyInclusion(JsonInclude.Include.NON_EMPTY)
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);

    private final Workspace workspace;
    private final ReentrantLock lock = new ReentrantLock();

    public WorkbenchStore(@Nonnull Workspace workspace) {
        this.workspace = workspace;
    }

    /** What an operation sees of the file. */
    public final class Document {

        private final ObjectNode root;
        private boolean changed;

        private Document(ObjectNode root) {
            this.root = root;
        }

        /** The entries of a section, empty if the file has none. */
        @Nonnull
        public <T> List<T> list(@Nonnull Section<T> section) {
            JsonNode node = root.get(section.key());
            List<T> entries = new ArrayList<>();
            if (node == null || node.isNull()) {
                return entries;
            }
            if (!node.isArray()) {
                throw invalid("'" + section.key() + "' must be a list", null);
            }
            for (JsonNode entry : node) {
                try {
                    entries.add(YAML.treeToValue(entry, section.type()));
                } catch (JsonProcessingException e) {
                    throw invalid("An entry of '" + section.key() + "' cannot be read: " + e.getOriginalMessage(), e);
                } catch (IllegalArgumentException e) {
                    throw invalid("An entry of '" + section.key() + "' cannot be read: " + e.getMessage(), e);
                }
            }
            return entries;
        }

        /** Replaces the entries of a section; the file is written when the operation ends. */
        public <T> void set(@Nonnull Section<T> section, @Nonnull List<T> entries) {
            ArrayNode array = YAML.createArrayNode();
            entries.forEach(entry -> array.add(YAML.valueToTree(entry)));
            root.set(section.key(), array);
            changed = true;
        }
    }

    /** The entries of a section as the file has them now. */
    @Nonnull
    public <T> List<T> list(@Nonnull Section<T> section) {
        return read(document -> document.list(section));
    }

    /** Runs {@code reader} on the file as it is now; nothing is written. */
    @Nullable
    public <R> R read(@Nonnull Function<Document, R> reader) {
        lock.lock();
        try {
            return reader.apply(new Document(load()));
        } finally {
            lock.unlock();
        }
    }

    /** Runs {@code writer} on the file as it is now and writes it if the operation changed it. */
    @Nullable
    public <R> R update(@Nonnull Function<Document, R> writer) {
        lock.lock();
        try {
            Document document = new Document(load());
            R result = writer.apply(document);
            if (document.changed) {
                save(document.root);
            }
            return result;
        } finally {
            lock.unlock();
        }
    }

    private ObjectNode load() {
        Path file = workspace.file();
        if (!Files.isRegularFile(file)) {
            return YAML.createObjectNode();
        }
        try {
            String text = Files.readString(file, StandardCharsets.UTF_8);
            JsonNode node = text.isBlank() ? YAML.createObjectNode() : YAML.readTree(text);
            if (node == null || node.isNull() || node.isMissingNode()) {
                return YAML.createObjectNode();
            }
            if (!node.isObject()) {
                throw invalid("It must be a mapping of sections (servers, igs, suites)", null);
            }
            return (ObjectNode) node;
        } catch (JsonProcessingException e) {
            throw invalid(e.getOriginalMessage(), e);
        } catch (IOException e) {
            throw invalid("It cannot be read: " + e.getMessage(), e);
        }
    }

    private void save(ObjectNode root) {
        ObjectNode ordered = YAML.createObjectNode();
        ORDER.stream().filter(root::has).forEach(key -> ordered.set(key, root.get(key)));
        root.fieldNames().forEachRemaining(key -> {
            if (!ordered.has(key)) {
                ordered.set(key, root.get(key));
            }
        });
        Path file = workspace.file();
        try {
            Files.createDirectories(file.getParent());
            Path temporary = Files.createTempFile(file.getParent(), "workbench", ".yml.tmp");
            try {
                Files.writeString(temporary, YAML.writeValueAsString(ordered), StandardCharsets.UTF_8);
                Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } finally {
                Files.deleteIfExists(temporary);
            }
        } catch (IOException e) {
            throw WorkbenchException.withCause(WorkbenchException.Kind.WORKSPACE_INVALID, "The workspace file "
                    + file + " cannot be written: " + e.getMessage(), e);
        }
    }

    private WorkbenchException invalid(String problem, Throwable cause) {
        return WorkbenchException.withCause(WorkbenchException.Kind.WORKSPACE_INVALID, "The workspace file "
                + workspace.file() + " is not valid: " + problem, cause);
    }
}
