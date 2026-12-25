package at.hl7.testing.runner.app;

import at.hl7.testing.runner.core.config.RunConfiguration;
import org.springframework.boot.context.properties.bind.BindContext;
import org.springframework.boot.context.properties.bind.BindHandler;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.bind.PropertySourcesPlaceholdersResolver;
import org.springframework.boot.context.properties.source.ConfigurationPropertyName;
import org.springframework.boot.context.properties.source.ConfigurationPropertySource;
import org.springframework.boot.context.properties.source.ConfigurationPropertySources;
import org.springframework.boot.context.properties.source.IterableConfigurationPropertySource;
import org.springframework.boot.origin.Origin;
import org.springframework.core.env.CommandLinePropertySource;
import org.springframework.core.env.Environment;
import org.springframework.core.env.PropertySource;

import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.IntStream;

/**
 * The {@code testrunner.*} properties nobody reads, e.g. misspelled ones. The binder ignores them, so a misspelled
 * selection would run every TestScript.
 *
 * @param onCommandLine a description of each one given on the command line
 * @param elsewhere     a description of each one of a file, a system property or an environment variable
 */
record UnknownProperties(List<String> onCommandLine, List<String> elsewhere) {

    private static final ConfigurationPropertyName ROOT = ConfigurationPropertyName.of("testrunner");

    /** Compares the properties of all sources with those of {@link RunConfiguration} and of {@link RunCommand}. */
    static UnknownProperties of(Environment environment) {
        Set<String> onCommandLine = new LinkedHashSet<>();
        Set<String> elsewhere = new LinkedHashSet<>();
        for (ConfigurationPropertySource source : ConfigurationPropertySources.get(environment)) {
            if (source instanceof IterableConfigurationPropertySource names) {
                boolean commandLine = isCommandLine(source);
                Set<ConfigurationPropertyName> known = known(source, environment);
                Set<ConfigurationPropertyName> unknown = new HashSet<>();
                for (ConfigurationPropertyName name : names) {
                    firstUnknown(name, known).filter(unknown::add).ifPresent(found ->
                            (commandLine ? onCommandLine : elsewhere).add(describe(found, known,
                                    commandLine ? null : Origin.from(source.getConfigurationProperty(name)))));
                }
            }
        }
        return new UnknownProperties(List.copyOf(onCommandLine), List.copyOf(elsewhere));
    }

    /**
     * Every name the binder looks at, set or not, if {@code source} were the only one. Several sources are not looked at
     * together, because a list of one replaces the list of another: the binder would not look at the replaced one. What
     * cannot be converted is no concern here; it has already kept the application from starting.
     */
    private static Set<ConfigurationPropertyName> known(ConfigurationPropertySource source, Environment environment) {
        Set<ConfigurationPropertyName> known = new HashSet<>();
        known.add(ROOT);
        RunCommand.PROPERTIES.forEach(name -> known.add(ConfigurationPropertyName.of(name)));
        Binder binder = new Binder(List.of(source), new PropertySourcesPlaceholdersResolver(environment));
        binder.bind(ROOT, Bindable.of(RunConfiguration.class), new BindHandler() {
            @Override
            public <T> Bindable<T> onStart(ConfigurationPropertyName name, Bindable<T> target, BindContext context) {
                known.add(name);
                return target;
            }

            @Override
            public Object onFailure(ConfigurationPropertyName name, Bindable<?> target, BindContext context,
                                    Exception error) {
                return null;
            }
        });
        return known;
    }

    /** The unknown name closest to the root: for {@code testrunner.fhir-sever.base-url} the misspelled server. */
    private static Optional<ConfigurationPropertyName> firstUnknown(ConfigurationPropertyName name,
                                                                    Set<ConfigurationPropertyName> known) {
        if (!ROOT.isAncestorOf(name)) {
            return Optional.empty();
        }
        return IntStream.rangeClosed(ROOT.getNumberOfElements() + 1, name.getNumberOfElements())
                .mapToObj(name::chop).filter(n -> !known.contains(n)).findFirst();
    }

    private static String describe(ConfigurationPropertyName unknown, Set<ConfigurationPropertyName> known,
                                   Origin origin) {
        List<String> siblings = known.stream().filter(unknown.getParent()::isParentOf)
                .map(name -> name.getLastElement(ConfigurationPropertyName.Form.DASHED)).sorted().toList();
        return unknown + ": unknown property" + (origin == null ? "" : " (" + origin + ")")
                + (siblings.isEmpty() ? "" : ", " + unknown.getParent() + " has: " + String.join(", ", siblings));
    }

    private static boolean isCommandLine(ConfigurationPropertySource source) {
        return source.getUnderlyingSource() instanceof PropertySource<?> underlying
                && underlying.getName().equals(CommandLinePropertySource.COMMAND_LINE_PROPERTY_SOURCE_NAME);
    }
}
