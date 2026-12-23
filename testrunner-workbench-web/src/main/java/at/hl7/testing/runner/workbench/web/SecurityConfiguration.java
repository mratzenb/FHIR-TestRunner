package at.hl7.testing.runner.workbench.web;

import at.hl7.testing.runner.workbench.web.security.AccessToken;
import at.hl7.testing.runner.workbench.web.security.SecurityFilter;
import at.hl7.testing.runner.workbench.web.security.SecurityStartupCheck;
import jakarta.annotation.Nonnull;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.web.server.context.WebServerInitializedEvent;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.ApplicationListener;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.core.env.Environment;

/**
 * The security of a local tool (ADR-0031): loopback only, an access token per start, {@code Host} and {@code Origin}
 * checked, and the link to open printed at start.
 */
@Configuration(proxyBeanMethods = false)
class SecurityConfiguration {

    private static final Logger log = LoggerFactory.getLogger(SecurityConfiguration.class);

    @Bean
    @Nonnull
    AccessToken accessToken(@Nonnull WorkbenchProperties properties) {
        return AccessToken.of(properties.token());
    }

    /** Refuses a bind address that is not loopback, before the server starts. */
    @Bean
    @Nonnull
    SecurityStartupGuard securityStartupGuard(@Nonnull Environment environment,
                                              @Nonnull WorkbenchProperties properties) {
        SecurityStartupCheck.check(environment.getProperty("server.address"), properties.allowRemote(),
                properties.token() != null && !properties.token().isBlank());
        return new SecurityStartupGuard();
    }

    @Bean
    @Nonnull
    FilterRegistrationBean<SecurityFilter> securityFilter(@Nonnull AccessToken token,
                                                          @Nonnull WorkbenchProperties properties) {
        FilterRegistrationBean<SecurityFilter> registration = new FilterRegistrationBean<>(
                new SecurityFilter(token, properties.allowedHostsOrNone()));
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE);
        return registration;
    }

    /** Prints the link to open; the only place the token is shown. */
    @Bean
    @Nonnull
    ApplicationListener<WebServerInitializedEvent> startupLink(@Nonnull AccessToken token,
                                                               @Nonnull Environment environment) {
        return event -> {
            String address = environment.getProperty("server.address", "127.0.0.1");
            String host = address.isBlank() || address.equals("0.0.0.0") ? "127.0.0.1" : address;
            log.info("The workbench is running. Open http://{}:{}/?token={} (the token is new at every start unless"
                    + " workbench.token is set)", host.contains(":") ? "[" + host + "]" : host,
                    event.getWebServer().getPort(), token.value());
        };
    }

    /** Marks that the startup check ran. */
    static final class SecurityStartupGuard {
    }
}
