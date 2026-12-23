package at.hl7.testing.runner.workbench.author;

import jakarta.annotation.Nonnull;
import jakarta.annotation.Nullable;

import java.util.List;

/**
 * A fixture a TestScript declares, and what finds its resource – the answer, before a run, to "which file is that?" and to
 * the {@code Load} error a run would give (ADR-0038).
 *
 * @param id           the fixture id
 * @param reference    {@code fixture.resource.reference} as written, {@code null} if the fixture names no resource
 * @param origin       {@code example-instance}, {@code contained}, {@code none} (it only reserves its id) or {@code missing}
 *                     (the reference leads nowhere: a run reports a {@code Load} error)
 * @param file         the file it resolves to, by name; {@code null} unless the origin is {@code example-instance}
 * @param location     where that file is: {@code suite}, or {@code draft} for a file of the draft that is checked
 * @param tried        for {@code missing}: the file names the runner looked for
 * @param autocreate   whether the runner creates it on the server before the setup
 * @param autodelete   whether the runner deletes it after the teardown
 * @param resourceType the {@code resourceType} of the resource, {@code null} if it has none
 * @param resourceId   its {@code id}, {@code null} if it has none
 * @param usedBy       where an action or a variable names the fixture, e.g. {@code Test 'create', action 1: sourceId}
 * @param notes        what to know about it: what this runner does that the specification does not (placeholders, rewritten
 *                     references), and the portable alternative – information, never a block
 */
public record FixtureLink(@Nonnull String id, @Nullable String reference, @Nonnull String origin, @Nullable String file,
                          @Nullable String location, @Nonnull List<String> tried, boolean autocreate, boolean autodelete,
                          @Nullable String resourceType, @Nullable String resourceId, @Nonnull List<String> usedBy,
                          @Nonnull List<String> notes) {

    public FixtureLink {
        tried = List.copyOf(tried);
        usedBy = List.copyOf(usedBy);
        notes = List.copyOf(notes);
    }
}
