package at.hl7.testing.runner.workbench.web;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import at.hl7.testing.runner.workbench.run.RunEvent;
import jakarta.annotation.Nonnull;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.ResolvableType;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Parameter;
import java.lang.reflect.RecordComponent;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * {@code openapi.yaml} is the contract between this module and the front end (ADR-0029, ADR-0030), written by hand, so
 * a test keeps it honest in both directions: every mapped route is in it and the reverse, and every record that a
 * controller takes or returns is a schema with the properties of that record, required where the record says
 * {@code @Nonnull}. A change of a controller or a record that the document does not follow fails here; the front end's
 * types are generated from the document, so a contract change that the front end does not follow fails its compile.
 */
class OpenApiContractTest extends WebTestSupport {

    private static final String DOCUMENT = "/workbench/openapi.yaml";
    private static final Set<String> METHODS = Set.of("get", "put", "post", "delete", "patch", "head", "options");

    @Autowired
    @Qualifier("requestMappingHandlerMapping")
    RequestMappingHandlerMapping mappings;

    private static JsonNode document() throws IOException {
        try (InputStream in = OpenApiContractTest.class.getResourceAsStream(DOCUMENT)) {
            return new ObjectMapper(new YAMLFactory()).readTree(in);
        }
    }

    @Test
    void everyMappedRouteIsInTheDocumentAndEveryOperationOfTheDocumentIsMapped() throws IOException {
        Set<String> mapped = new TreeSet<>();
        mappings.getHandlerMethods().forEach((info, handler) -> {
            if (info.getPathPatternsCondition() == null) {
                return;
            }
            for (String pattern : info.getPathPatternsCondition().getPatternValues()) {
                if (pattern.startsWith("/api/v1")) {
                    info.getMethodsCondition().getMethods().forEach(method -> mapped.add(method.name() + " "
                            + pattern.substring("/api/v1".length()).replaceAll("\\{[^}/]+}", "{}")));
                }
            }
        });
        JsonNode document = document();
        Set<String> documented = new TreeSet<>();
        Set<String> operationIds = new LinkedHashSet<>();
        document.get("paths").fieldNames().forEachRemaining(path -> document.get("paths").get(path).fieldNames()
                .forEachRemaining(method -> {
                    if (METHODS.contains(method)) {
                        documented.add(method.toUpperCase() + " " + path.replaceAll("\\{[^}/]+}", "{}"));
                        String id = document.get("paths").get(path).get(method).path("operationId").asText();
                        assertThat(id).as("operationId of " + method + " " + path).isNotEmpty();
                        assertThat(operationIds.add(id)).as("operationId " + id + " is unique").isTrue();
                    }
                }));

        assertThat(mapped).as("routes under /api/v1 that are mapped").isNotEmpty();
        assertThat(documented).as("operations of openapi.yaml").isEqualTo(mapped);
        assertThat(document.get("servers").get(0).get("url").asText()).isEqualTo("/api/v1");
    }

    @Test
    void everySchemaHasThePropertiesOfTheRecordItDescribesAndNothingIsOrphaned() throws IOException {
        JsonNode schemas = document().get("components").get("schemas");
        Map<String, Class<?>> records = new LinkedHashMap<>();
        for (HandlerMethod handler : mappings.getHandlerMethods().values()) {
            if (!handler.getBeanType().getName().startsWith("at.hl7.testing.runner.workbench.web.api")) {
                continue;
            }
            collect(ResolvableType.forMethodReturnType(handler.getMethod()), records);
            for (Parameter parameter : handler.getMethod().getParameters()) {
                if (parameter.isAnnotationPresent(RequestBody.class)) {
                    collect(ResolvableType.forType(parameter.getParameterizedType()), records);
                }
            }
        }

        // what a server-sent event carries is not in any signature (the handler returns an emitter): named here, once
        records.put("RunEvent", RunEvent.class);

        List<String> problems = new ArrayList<>();
        records.forEach((name, type) -> {
            JsonNode schema = schemas.get(name);
            if (schema == null) {
                problems.add(name + " (" + type.getName() + ") has no schema");
                return;
            }
            Set<String> properties = new TreeSet<>();
            Set<String> required = new TreeSet<>();
            for (RecordComponent component : type.getRecordComponents()) {
                JsonProperty named = component.getAccessor().getAnnotation(JsonProperty.class);
                String property = named == null ? component.getName() : named.value();
                properties.add(property);
                if (component.getType().isPrimitive() || component.isAnnotationPresent(Nonnull.class)) {
                    required.add(property);
                }
            }
            Set<String> documentedProperties = new TreeSet<>();
            schema.path("properties").fieldNames().forEachRemaining(documentedProperties::add);
            Set<String> documentedRequired = new TreeSet<>();
            schema.path("required").forEach(r -> documentedRequired.add(r.asText()));
            if (!documentedProperties.equals(properties)) {
                problems.add(name + " has the properties " + documentedProperties + ", the record has " + properties);
            }
            if (!documentedRequired.equals(required)) {
                problems.add(name + " requires " + documentedRequired + ", the record says @Nonnull or primitive for "
                        + required);
            }
        });
        Set<String> orphans = new TreeSet<>();
        schemas.fieldNames().forEachRemaining(orphans::add);
        orphans.removeAll(records.keySet());
        orphans.remove("Problem");

        assertThat(problems).isEmpty();
        assertThat(orphans).as("schemas that no controller uses").isEmpty();
    }

    /** The records of the workbench a type is made of, by simple name, through lists, maps, optionals and nesting. */
    private static void collect(ResolvableType type, Map<String, Class<?>> records) {
        Class<?> raw = type.resolve();
        if (raw == null) {
            return;
        }
        if (raw.isRecord() && raw.getName().startsWith("at.hl7.testing.runner.workbench")) {
            if (records.putIfAbsent(raw.getSimpleName(), raw) != null) {
                return;
            }
            for (RecordComponent component : raw.getRecordComponents()) {
                collect(ResolvableType.forType(component.getGenericType()), records);
            }
            return;
        }
        for (ResolvableType generic : type.getGenerics()) {
            collect(generic, records);
        }
    }
}
