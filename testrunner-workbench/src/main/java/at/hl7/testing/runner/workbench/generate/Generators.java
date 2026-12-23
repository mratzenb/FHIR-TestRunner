package at.hl7.testing.runner.workbench.generate;

import at.hl7.testing.runner.core.model.FhirVersion;
import at.hl7.testing.runner.core.spi.FhirVersionRegistry;
import at.hl7.testing.runner.workbench.common.WorkbenchException;
import at.hl7.testing.runner.workbench.generator.GenerationException;
import at.hl7.testing.runner.workbench.generator.Generator;
import at.hl7.testing.runner.workbench.generator.GeneratorInfo;
import at.hl7.testing.runner.workbench.generator.GeneratorOption;
import at.hl7.testing.runner.workbench.generator.TargetKind;
import jakarta.annotation.Nonnull;
import jakarta.annotation.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The generators the workbench can offer: its own and the adapters found with {@link java.util.ServiceLoader} (ADR-0037).
 * An adapter is on the class path because the application was built with it; nothing is loaded from the UI or from a folder.
 * Each is told its settings once ({@code workbench.generators.<id>.*}); one that works off this machine is <em>off until it is
 * turned on</em> ({@code enabled=true}), and one whose settings cannot be used is listed with the reason and never run.
 *
 * <p>The generators' FHIR versions are cut to those that have a module here: a version a generator declares and no module
 * serves is not offered ([ADR-0033]).
 */
public final class Generators {

    private record Entry(Generator generator, boolean builtIn, String problem) {
    }

    private final Map<String, Entry> entries = new LinkedHashMap<>();
    private final FhirVersionRegistry versions;
    private final GenerationSettings settings;

    /**
     * @param builtIn  the workbench's own generators
     * @param adapters the adapters found on the class path
     */
    public Generators(@Nonnull FhirVersionRegistry versions, @Nonnull GenerationSettings settings,
                      @Nonnull List<Generator> builtIn, @Nonnull List<Generator> adapters) {
        this.versions = versions;
        this.settings = settings;
        builtIn.forEach(generator -> register(generator, true));
        adapters.forEach(generator -> register(generator, false));
    }

    private void register(Generator generator, boolean builtIn) {
        String id = generator.info().id();
        if (entries.containsKey(id)) {
            throw new IllegalStateException("Two generators have the id '" + id + "'");
        }
        String problem = null;
        try {
            generator.configure(settings.generators().getOrDefault(id, Map.of()));
        } catch (GenerationException e) {
            problem = "Its settings cannot be used: " + e.getMessage();
        } catch (RuntimeException e) {
            problem = "It failed to start: " + e;
        }
        entries.put(id, new Entry(generator, builtIn, problem));
    }

    /** The generators, the workbench's own first. */
    @Nonnull
    public List<GeneratorView> list() {
        List<GeneratorView> views = new ArrayList<>();
        entries.values().forEach(entry -> views.add(view(entry)));
        return views;
    }

    /**
     * The generator that can be used.
     *
     * @throws WorkbenchException {@code generator-failed} if there is none of that id, it is off, or its settings cannot be
     *                            used
     */
    @Nonnull
    public Generator require(@Nonnull String id) {
        Entry entry = entries.get(id);
        if (entry == null) {
            throw WorkbenchException.of(WorkbenchException.Kind.GENERATOR_FAILED, "There is no generator '" + id
                    + "'; there are " + entries.keySet());
        }
        String problem = unusable(entry);
        if (problem != null) {
            throw WorkbenchException.of(WorkbenchException.Kind.GENERATOR_FAILED, "The generator '" + id
                    + "' cannot be used: " + problem);
        }
        return entry.generator();
    }

    /** The FHIR versions a generator can generate for here: those it declares and that have a module. */
    @Nonnull
    public List<FhirVersion> versionsOf(@Nonnull Generator generator) {
        return generator.info().versions().stream().filter(versions.versions()::contains).sorted().toList();
    }

    private GeneratorView view(Entry entry) {
        GeneratorInfo info = entry.generator().info();
        String problem = unusable(entry);
        return new GeneratorView(info.id(), info.label(), info.description(), info.version(),
                info.accepts().stream().map(Generators::kebab).sorted().toList(),
                versionsOf(entry.generator()).stream().map(Enum::name).toList(),
                info.options().stream().map(Generators::option).toList(), info.deterministic(), info.local(),
                problem == null, entry.builtIn(), problem);
    }

    private String unusable(Entry entry) {
        if (entry.problem() != null) {
            return entry.problem();
        }
        GeneratorInfo info = entry.generator().info();
        if (!info.local() && !"true".equalsIgnoreCase(settings.generators().getOrDefault(info.id(), Map.of())
                .get("enabled"))) {
            return "It does not work on this machine only, so it is off until it is turned on: set"
                    + " workbench.generators." + info.id() + ".enabled=true. What it is given leaves the machine";
        }
        if (versionsOf(entry.generator()).isEmpty()) {
            return "No FHIR version it generates for has a module here";
        }
        return null;
    }

    private static OptionView option(GeneratorOption option) {
        return new OptionView(option.name(), option.label(), option.description(), kebab(option.type()),
                option.defaultValue(), option.allowedValues(), option.required());
    }

    static String kebab(Enum<?> value) {
        return value.name().toLowerCase(Locale.ROOT).replace('_', '-');
    }

    /** The target kind named in the API, {@code resource-type} for {@link TargetKind#RESOURCE_TYPE}. */
    @Nullable
    static TargetKind targetKind(@Nullable String text) {
        if (text == null) {
            return null;
        }
        try {
            return TargetKind.valueOf(text.trim().toUpperCase(Locale.ROOT).replace('-', '_'));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
