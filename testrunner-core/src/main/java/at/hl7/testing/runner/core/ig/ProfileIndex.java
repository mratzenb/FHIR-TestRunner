package at.hl7.testing.runner.core.ig;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

/**
 * The profiles an IG defines, found in its folder: from the {@code .index.json} a package has – the IG Publisher writes
 * one, with the canonical URL, type, kind and derivation of every definition, so no file has to be opened – else by
 * reading the files. Only JSON is read. A file that looks like a StructureDefinition and cannot be read is
 * {@link #notIndexed()}, never dropped.
 */
final class ProfileIndex {

    private static final Logger log = LoggerFactory.getLogger(ProfileIndex.class);
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final JsonFactory FACTORY = new JsonFactory();
    private static final int MAX_DEPTH = 4;

    private final List<IgProfile> profiles;
    private final List<String> notIndexed;
    private final Set<String> fhirVersions;

    private ProfileIndex(List<IgProfile> profiles, List<String> notIndexed, Set<String> fhirVersions) {
        this.profiles = profiles;
        this.notIndexed = notIndexed;
        this.fhirVersions = fhirVersions;
    }

    List<IgProfile> profiles() {
        return profiles;
    }

    List<String> notIndexed() {
        return notIndexed;
    }

    /** The FHIR versions the definitions name ({@code StructureDefinition.fhirVersion}), when read from the files. */
    Set<String> fhirVersions() {
        return fhirVersions;
    }

    /** The profiles of a package: its {@code .index.json} if it has a readable one, else the files of its folder. */
    static ProfileIndex ofPackage(Path directory) {
        Path index = directory.resolve(".index.json");
        if (Files.isRegularFile(index)) {
            try {
                return fromIndex(directory, JSON.readTree(index.toFile()));
            } catch (IOException e) {
                log.debug("Cannot read {}, reading the files instead: {}", index, e.toString());
            }
        }
        return ofFolder(directory);
    }

    /** The profiles of a folder: its StructureDefinition files, below it as far as {@value #MAX_DEPTH} levels. */
    static ProfileIndex ofFolder(Path directory) {
        List<Path> files;
        try (Stream<Path> walk = Files.walk(directory, MAX_DEPTH)) {
            files = walk.filter(Files::isRegularFile)
                    .filter(f -> !directory.relativize(f).getName(0).toString().startsWith("."))
                    .sorted(Comparator.comparing(f -> directory.relativize(f).toString()))
                    .toList();
        } catch (IOException e) {
            return new ProfileIndex(List.of(), List.of(directory + ": cannot be listed: " + e.getMessage()), Set.of());
        }
        Builder builder = new Builder();
        for (Path file : files) {
            builder.read(directory, file);
        }
        return builder.build();
    }

    /** The profile of one file. */
    static ProfileIndex ofFile(Path file) {
        Builder builder = new Builder();
        builder.read(file.toAbsolutePath().getParent(), file);
        return builder.build();
    }

    private static ProfileIndex fromIndex(Path directory, JsonNode index) {
        Builder builder = new Builder();
        for (JsonNode entry : index.path("files")) {
            if (!"StructureDefinition".equals(entry.path("resourceType").asText())) {
                continue;
            }
            String file = entry.path("filename").asText("");
            String url = entry.path("url").asText("");
            if (file.isEmpty() || url.isEmpty() || Path.of(file).getNameCount() != 1) {
                builder.notIndexed.add(file.isEmpty() ? "(an entry of .index.json without a filename)"
                        : file + ": the index lists no canonical URL for it");
                continue;
            }
            String name = text(entry, "name");
            if (name == null) { // the index has none; the definition does, near its top
                Summary summary = summarize(directory.resolve(file), builder.notIndexed);
                name = summary == null ? null : summary.name;
            }
            builder.profiles.add(new IgProfile(url, text(entry, "id"), name, text(entry, "type"), text(entry, "kind"),
                    text(entry, "derivation"), text(entry, "version"), file));
        }
        return builder.build();
    }

    private static String text(JsonNode entry, String field) {
        String value = entry.path(field).asText("");
        return value.isEmpty() ? null : value;
    }

    /** What the top level of a definition says; only scalars, so a large file is not held in memory. */
    private record Summary(String resourceType, String id, String url, String name, String version, String kind,
                           String type, String derivation, String fhirVersion) {
    }

    /**
     * Reads the scalars of the top level of a JSON resource.
     *
     * @return {@code null} if the file is no JSON object or cannot be read, with the reason added to {@code problems}
     */
    private static Summary summarize(Path file, List<String> problems) {
        Map<String, String> found = new HashMap<>();
        try (JsonParser parser = FACTORY.createParser(file.toFile())) {
            if (parser.nextToken() != JsonToken.START_OBJECT) {
                problems.add(file.getFileName() + ": is no JSON object");
                return null;
            }
            while (parser.nextToken() == JsonToken.FIELD_NAME) {
                String field = parser.currentName();
                JsonToken value = parser.nextToken();
                if (value.isScalarValue()) {
                    found.put(field, parser.getValueAsString());
                } else {
                    parser.skipChildren();
                }
            }
        } catch (IOException e) {
            problems.add(file.getFileName() + ": cannot be read: " + e.getMessage());
            return null;
        }
        return new Summary(found.get("resourceType"), found.get("id"), found.get("url"), found.get("name"),
                found.get("version"), found.get("kind"), found.get("type"), found.get("derivation"),
                found.get("fhirVersion"));
    }

    private static final class Builder {
        final List<IgProfile> profiles = new ArrayList<>();
        final List<String> notIndexed = new ArrayList<>();
        final Set<String> fhirVersions = new HashSet<>();

        void read(Path root, Path file) {
            String relative = root.relativize(file).toString().replace('\\', '/');
            String name = file.getFileName().toString();
            String lower = name.toLowerCase(Locale.ROOT);
            if (lower.endsWith(".xml")) {
                if (name.startsWith("StructureDefinition")) {
                    notIndexed.add(relative + ": XML is not read, only JSON");
                }
                return;
            }
            if (!lower.endsWith(".json") || name.equals("package.json") || name.equals(".index.json")
                    || name.equals("package.manifest.json")) {
                return;
            }
            List<String> problems = new ArrayList<>();
            Summary summary = summarize(file, problems);
            if (summary == null) {
                if (name.startsWith("StructureDefinition")) {
                    problems.forEach(p -> notIndexed.add(relative + ": " + p.substring(p.indexOf(": ") + 2)));
                }
                return;
            }
            if (!"StructureDefinition".equals(summary.resourceType)) {
                return;
            }
            if (summary.url == null || summary.url.isBlank()) {
                notIndexed.add(relative + ": the StructureDefinition has no canonical URL");
                return;
            }
            if (summary.fhirVersion != null) {
                fhirVersions.add(summary.fhirVersion);
            }
            profiles.add(new IgProfile(summary.url, summary.id, summary.name, summary.type, summary.kind,
                    summary.derivation, summary.version, relative));
        }

        ProfileIndex build() {
            return new ProfileIndex(List.copyOf(profiles), List.copyOf(notIndexed), Set.copyOf(fhirVersions));
        }
    }
}
