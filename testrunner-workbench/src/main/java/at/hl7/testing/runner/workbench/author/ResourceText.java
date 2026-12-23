package at.hl7.testing.runner.workbench.author;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.Nonnull;
import jakarta.annotation.Nullable;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import org.xml.sax.InputSource;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.List;

/**
 * Three things about a FHIR resource written as JSON or XML: its type, its id and the profiles it claims. Nothing is judged
 * here; the validator decides what is valid. XML is read without a DTD or external entities.
 *
 * @param resourceType the resource type, {@code null} if the document is no resource
 * @param id           the {@code id}
 * @param claims       {@code meta.profile}
 */
record ResourceText(@Nullable String resourceType, @Nullable String id, @Nonnull List<String> claims) {

    private static final ObjectMapper JSON = new ObjectMapper();

    /**
     * Reads the text.
     *
     * @throws IllegalArgumentException with the reason if it is no JSON or XML
     */
    static ResourceText parse(String text, String format) {
        return "xml".equals(format) ? xml(text) : json(text);
    }

    private static ResourceText json(String text) {
        JsonNode root;
        try {
            root = JSON.readTree(text);
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("It is no valid JSON: " + e.getOriginalMessage());
        }
        if (root != null && root.isArray()) {
            return new ResourceText(null, null, List.of()); // a JSON Patch document: a body, no resource
        }
        if (root == null || !root.isObject()) {
            throw new IllegalArgumentException("It is no JSON object: a FHIR resource is one");
        }
        List<String> claims = new ArrayList<>();
        root.path("meta").path("profile").forEach(p -> {
            if (p.isTextual()) {
                claims.add(p.asText());
            }
        });
        return new ResourceText(root.hasNonNull("resourceType") ? root.get("resourceType").asText() : null,
                root.hasNonNull("id") ? root.get("id").asText() : null, claims);
    }

    private static ResourceText xml(String text) {
        try {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setNamespaceAware(true);
            factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            factory.setExpandEntityReferences(false);
            Document document = factory.newDocumentBuilder().parse(new InputSource(new StringReader(text)));
            Element root = document.getDocumentElement();
            List<String> claims = new ArrayList<>();
            Element meta = child(root, "meta");
            if (meta != null) {
                NodeList profiles = meta.getChildNodes();
                for (int i = 0; i < profiles.getLength(); i++) {
                    if (profiles.item(i) instanceof Element e && "profile".equals(e.getLocalName())
                            && !e.getAttribute("value").isEmpty()) {
                        claims.add(e.getAttribute("value"));
                    }
                }
            }
            Element id = child(root, "id");
            return new ResourceText(root.getLocalName(), id == null || id.getAttribute("value").isEmpty() ? null
                    : id.getAttribute("value"), claims);
        } catch (Exception e) {
            throw new IllegalArgumentException("It is no valid XML: " + String.valueOf(e.getMessage()).strip());
        }
    }

    private static Element child(Element parent, String name) {
        for (Node node = parent.getFirstChild(); node != null; node = node.getNextSibling()) {
            if (node instanceof Element e && name.equals(e.getLocalName())) {
                return e;
            }
        }
        return null;
    }
}
