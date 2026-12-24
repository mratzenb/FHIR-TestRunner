package at.hl7.testing.runner.workbench;

import at.hl7.testing.runner.testsupport.SampleData;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The three compose files that start a HAPI FHIR server – the runner's {@code docker-compose.yml}, the server lab's and the
 * workbench demo's (ADR-0040) – name the same {@code hapiproject/hapi} release; the demo repeats the lab's settings instead of
 * extending its file, and this keeps the copies from drifting.
 */
class HapiImageTagTest {

    private static final Path REPOSITORY = SampleData.root().getParent();
    private static final Pattern IMAGE = Pattern.compile("^\\s*image:\\s*hapiproject/hapi:(\\S+)\\s*$", Pattern.MULTILINE);
    private static final List<String> COMPOSE_FILES = List.of("docker-compose.yml",
            "testrunner-server-lab/docker-compose.yml", "workbench-demo/docker-compose.yml");

    @Test
    void theRunnersTheLabsAndTheDemosComposeFilesUseOneHapiRelease() throws IOException {
        Set<String> all = new LinkedHashSet<>();
        for (String file : COMPOSE_FILES) {
            Set<String> tags = tagsIn(REPOSITORY.resolve(file));
            assertThat(tags).as("the HAPI image tags in " + file).hasSize(1);
            all.addAll(tags);
        }

        assertThat(all).as("the HAPI image tags of " + COMPOSE_FILES).hasSize(1);
    }

    private static Set<String> tagsIn(Path composeFile) throws IOException {
        Set<String> tags = new LinkedHashSet<>();
        Matcher matcher = IMAGE.matcher(Files.readString(composeFile));
        while (matcher.find()) {
            tags.add(matcher.group(1));
        }
        return tags;
    }
}
