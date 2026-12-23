package at.hl7.testing.runner.workbench.web;

import at.hl7.testing.runner.core.config.HttpConfig;
import at.hl7.testing.runner.core.config.PackagesConfig;
import at.hl7.testing.runner.core.http.JdkHttpTransport;
import at.hl7.testing.runner.core.spi.FhirVersionRegistry;
import at.hl7.testing.runner.workbench.Workbench;
import at.hl7.testing.runner.workbench.WorkbenchConfig;
import at.hl7.testing.runner.workbench.explore.EvaluationLimits;
import at.hl7.testing.runner.workbench.explore.Explorer;
import at.hl7.testing.runner.workbench.ig.IgEntries;
import at.hl7.testing.runner.workbench.server.ServerProfiles;
import at.hl7.testing.runner.workbench.suite.Suites;
import jakarta.annotation.Nonnull;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

/**
 * The beans of the workbench: the services of {@code testrunner-workbench}, built from {@code workbench.*}. The services
 * are the same objects a CLI or an IDE plugin would use; the controllers only call them.
 */
@Configuration(proxyBeanMethods = false)
class WorkbenchConfiguration {

    @Bean(destroyMethod = "close")
    @Nonnull
    Workbench workbench(@Nonnull WorkbenchProperties properties, @Nonnull FhirVersionRegistry versions) {
        WorkbenchProperties.Packages packages = properties.packages();
        WorkbenchProperties.Http http = properties.http();
        WorkbenchProperties.Evaluation evaluation = properties.evaluation();
        HttpConfig httpConfig = new HttpConfig(http == null ? null : http.connectTimeout(),
                http == null ? null : http.requestTimeout(), null);
        WorkbenchConfig config = new WorkbenchConfig(properties.workspaceOrDefault(),
                packages == null ? null : new PackagesConfig(packages.cacheDir(), packages.registry(),
                        packages.ciBuild()), httpConfig, properties.redactHeaders(),
                evaluation == null ? null : new EvaluationLimits(evaluation.timeout(), evaluation.threads(),
                        evaluation.maxValues(), evaluation.maxCharacters(), evaluation.maxBodyShown()));
        // requests of the explorer are shown as they are answered: a redirect is the user's step (ADR-0031)
        JdkHttpTransport transport = new JdkHttpTransport(new HttpConfig(httpConfig.connectTimeout(),
                httpConfig.requestTimeout(), false));
        return Workbench.create(config, transport, versions, Clock.systemDefaultZone(), System::getenv, transport);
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
}
