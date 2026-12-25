package at.hl7.testing.runner.core.config;

import java.net.URI;
import java.time.Duration;
import java.util.List;

/** Checks of single values: each adds a problem that names the property, or nothing. An absent value is no problem here. */
final class ValueProblems {

    private ValueProblems() {
    }

    /** @param withoutIt what applies if the property is left out, e.g. {@code no limit} */
    static void positive(String property, Duration value, String withoutIt, List<String> problems) {
        if (value != null && (value.isZero() || value.isNegative())) {
            problems.add(property + " must be positive, is " + value + "; leave it out for " + withoutIt);
        }
    }

    /** {@code localhost:8080/fhir} is a URI too, with the scheme {@code localhost}; nothing can be sent there. */
    static void httpUrl(String property, URI value, List<String> problems) {
        if (value != null && (value.getHost() == null
                || !"http".equalsIgnoreCase(value.getScheme()) && !"https".equalsIgnoreCase(value.getScheme()))) {
            problems.add(property + " '" + value + "' is no http(s) URL with a host");
        }
    }
}
