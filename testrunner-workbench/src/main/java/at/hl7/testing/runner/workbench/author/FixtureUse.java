package at.hl7.testing.runner.workbench.author;

import jakarta.annotation.Nonnull;

import java.util.List;

/**
 * A TestScript that uses a fixture.
 *
 * @param testScript the TestScript's file
 * @param fixtureId  the id the TestScript gives the fixture
 * @param places     where an action or variable names it, e.g. {@code Test 'create', action 1: sourceId}
 */
public record FixtureUse(@Nonnull String testScript, @Nonnull String fixtureId, @Nonnull List<String> places) {

    public FixtureUse {
        places = List.copyOf(places);
    }
}
