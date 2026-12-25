package at.hl7.testing.runner.workbench.web;

import at.hl7.testing.runner.core.config.HttpConfig;
import at.hl7.testing.runner.core.config.PackagesConfig;
import at.hl7.testing.runner.core.config.ValidationConfig;
import at.hl7.testing.runner.core.config.ValidatorMode;
import at.hl7.testing.runner.core.engine.RunListener;
import at.hl7.testing.runner.core.http.JdkHttpTransport;
import at.hl7.testing.runner.core.spi.FhirVersionRegistry;
import at.hl7.testing.runner.workbench.Workbench;
import at.hl7.testing.runner.workbench.WorkbenchConfig;
import at.hl7.testing.runner.workbench.explore.EvaluationLimits;
import at.hl7.testing.runner.workbench.author.Fixtures;
import at.hl7.testing.runner.workbench.author.TestScriptStructure;
import at.hl7.testing.runner.workbench.author.TestScripts;
import at.hl7.testing.runner.workbench.explore.ExchangeValidator;
import at.hl7.testing.runner.workbench.explore.Explorer;
import at.hl7.testing.runner.workbench.generate.Drafts;
import at.hl7.testing.runner.workbench.generate.GenerationSettings;
import at.hl7.testing.runner.workbench.generate.Generations;
import at.hl7.testing.runner.workbench.generate.Generators;
import at.hl7.testing.runner.workbench.generate.Suggestions;
import at.hl7.testing.runner.workbench.validate.Validators;
import at.hl7.testing.runner.workbench.ig.IgEntries;
import at.hl7.testing.runner.workbench.server.ServerProfiles;
import at.hl7.testing.runner.workbench.suite.Suites;
import at.hl7.testing.runner.workbench.run.Runs;
import jakarta.annotation.Nonnull;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;
import java.util.Map;

/**
 * The beans of the workbench: the services of {@code testrunner-workbench}, built from {@code workbench.*}. The services
 * are the same objects a CLI or an IDE plugin would use; the controllers only call them.
 */
@Configuration(proxyBeanMethods = false)
class WorkbenchConfiguration {

    @Bean(destroyMethod = "close")
    @Nonnull
    Workbench workbench(@Nonnull WorkbenchProperties properties, @Nonnull FhirVersionRegistry versions,
                        @Nonnull ObjectProvider<RunListener> runListeners) {
        WorkbenchProperties.Packages packages = properties.packages();
        WorkbenchProperties.Http http = properties.http();
        WorkbenchProperties.Evaluation evaluation = properties.evaluation();
        HttpConfig httpConfig = new HttpConfig(http == null ? null : http.connectTimeout(),
                http == null ? null : http.requestTimeout(), null);
        WorkbenchConfig config = new WorkbenchConfig(properties.workspaceOrDefault(),
                packages == null ? null : new PackagesConfig(packages.cacheDir(), packages.registry(),
                        packages.ciBuild()), httpConfig, properties.redactHeaders(),
                evaluation == null ? null : new EvaluationLimits(evaluation.timeout(), evaluation.threads(),
                        evaluation.maxValues(), evaluation.maxCharacters(), evaluation.maxBodyShown()),
                validation(properties.validation()), generation(properties.generation(), properties.generators()));
        // requests of the explorer are shown as they are answered: a redirect is the user's step (ADR-0031)
        JdkHttpTransport transport = new JdkHttpTransport(new HttpConfig(httpConfig.connectTimeout(),
                httpConfig.requestTimeout(), false));
        // the listeners of the application – the one that writes testrunner.log into the run's folder – hear every run
        return Workbench.create(config, transport, versions, Clock.systemDefaultZone(), System::getenv, transport,
                runListeners.orderedStream().toList());
    }

    /** The managed validator of the settings; none without {@code workbench.validation.validator-jar}. */
    private static ValidationConfig validation(WorkbenchProperties.Validation validation) {
        if (validation == null) {
            return null;
        }
        return new ValidationConfig(validation.enabled(), validation.mode() == null ? ValidatorMode.SERVER
                : validation.mode(), validation.validatorJar(), validation.javaExecutable(), validation.jvmArguments(),
                validation.terminologyServer(), validation.locale(), validation.timeout(), null, null, null, null);
    }

    private static GenerationSettings generation(WorkbenchProperties.Generation generation,
                                                 Map<String, Map<String, String>> generators) {
        return new GenerationSettings(generation == null ? null : generation.timeout(),
                generation == null ? 0 : generation.maxArtifacts(),
                generation == null ? 0 : generation.maxArtifactCharacters(), generators);
    }

    @Bean
    @Nonnull
    ServerProfiles serverProfiles(@Nonnull Workbench workbench) {
        return workbench.servers();
    }

    @Bean
    @Nonnull
    IgEntries igEntries(@Nonnull Workbench workbench) {
        return workbench.igs();
    }

    @Bean
    @Nonnull
    Suites suites(@Nonnull Workbench workbench) {
        return workbench.suites();
    }

    @Bean(destroyMethod = "")
    @Nonnull
    Explorer explorer(@Nonnull Workbench workbench) {
        return workbench.explorer();
    }

    @Bean(destroyMethod = "")
    @Nonnull
    Validators validators(@Nonnull Workbench workbench) {
        return workbench.validators();
    }

    @Bean
    @Nonnull
    TestScripts testScripts(@Nonnull Workbench workbench) {
        return workbench.testScripts();
    }

    @Bean
    @Nonnull
    TestScriptStructure testScriptStructure(@Nonnull Workbench workbench) {
        return workbench.testScriptStructure();
    }

    @Bean
    @Nonnull
    Fixtures fixtures(@Nonnull Workbench workbench) {
        return workbench.fixtures();
    }

    @Bean
    @Nonnull
    Generators generators(@Nonnull Workbench workbench) {
        return workbench.generators();
    }

    @Bean(destroyMethod = "")
    @Nonnull
    Generations generations(@Nonnull Workbench workbench) {
        return workbench.generations();
    }

    @Bean
    @Nonnull
    Drafts drafts(@Nonnull Workbench workbench) {
        return workbench.drafts();
    }

    @Bean
    @Nonnull
    Suggestions suggestions(@Nonnull Workbench workbench) {
        return workbench.suggestions();
    }

    @Bean
    @Nonnull
    ExchangeValidator exchangeValidator(@Nonnull Workbench workbench) {
        return workbench.exchangeValidator();
    }

    @Bean(destroyMethod = "")
    @Nonnull
    Runs runs(@Nonnull Workbench workbench) {
        return workbench.runs();
    }
}
