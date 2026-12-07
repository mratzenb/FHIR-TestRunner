package at.hl7.testing.runner.lab;

import at.hl7.testing.runner.core.model.FhirVersion;
import at.hl7.testing.runner.lab.LabScript.Op;
import org.junit.jupiter.api.Test;

/**
 * Expressions and paths on the Bundle of a search: entries, totals, sorting, summaries and following the paging links.
 * HAPI's cache of search results is off in the lab server, so a search sees the resources the script has just created.
 */
class SearchBundlesIT extends LabIT {

    private static final String BUCHER = "Patient/HL7ATCorePatientExample03-deceasedBoolean";
    private static final String MUSTERMANN = "Patient/HL7ATCorePatientExample01";

    @Test
    void entriesOfASearch() {
        lab.run(LabScript.named("search-entries")
                .fixture("mustermann", MUSTERMANN)
                .fixture("bucher", BUCHER)
                .search("Patient", "?family=Bucher,Mustermann&_sort=family")
                .status(200)
                .contentType("json")
                .expression("Bundle.type", "searchset")
                .expression("Bundle.entry.count()", "2")
                .expression("Bundle.entry.resource.name.family.join(',')", "Bucher,Mustermann")   // a list needs join()
                .expression("Bundle.entry.search.mode.distinct()", "match")
                .expression("Bundle.entry.fullUrl.first()", Op.CONTAINS, "/Patient/")
                .expression("Bundle.entry.resource.where(name.family = 'Mustermann').gender", "male")
                .path("$.entry[0].resource.name[0].family", "Bucher")
                .path("$.entry[1].resource.name[0].family", "Mustermann")
                .path("$.entry[?(@.resource.name[0].family=='Bucher')].resource.birthDate", "1990-12-24")
                .path("$.entry[*].resource.id", Op.NOT_EMPTY)).assertPassed();
    }

    @Test
    void summaryAndElementsShrinkTheAnswer() {
        lab.run(LabScript.named("search-summary-elements")
                .fixture("bucher", BUCHER)
                .search("Patient", "?family=Bucher&_summary=count")
                .expression("Bundle.total", "1")
                .expression("Bundle.entry", Op.EMPTY)
                .search("Patient", "?family=Bucher&_elements=name")
                .expression("Bundle.entry.resource.name.family", "Bucher")
                .expression("Bundle.entry.resource.gender", Op.EMPTY)
                .expression("Bundle.entry.resource.meta.tag.code", "SUBSETTED")).assertPassed();
    }

    /** HAPI names the link to the page before {@code previous} in R4 and {@code prev} (the IANA relation) in R5. */
    @Test
    void followingThePagingLinks() {
        String previous = lab.version() == FhirVersion.R5 ? "prev" : "previous";
        lab.run(LabScript.named("search-paging")
                .fixture("mustermann", MUSTERMANN)
                .fixture("bucher", BUCHER)
                .search("Patient", "?family=Bucher,Mustermann&_sort=family&_count=1&_total=accurate").as("first")
                .expression("Bundle.total", "2")
                .expression("Bundle.entry.count()", "1")
                .expression("Bundle.entry.resource.name.family", "Bucher")
                .expression("Bundle.link.where(relation = 'next').exists()", "true")
                .expression("Bundle.link.where(relation = '" + previous + "').exists()", "false")
                .variableFromPath("next", "$.link[?(@.relation=='next')].url", "first")
                .fetch("${next}").as("second")
                .expression("Bundle.entry.resource.name.family", "Mustermann")
                .expression("Bundle.link.where(relation = '" + previous + "').exists()", "true")
                .expression("Bundle.link.where(relation = 'next').exists()", "false")).assertPassed();
    }
}
