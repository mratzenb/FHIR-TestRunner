package at.hl7.testing.runner.workbench.web;

import at.hl7.testing.runner.workbench.web.security.SecurityStartupCheck;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;

import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Loopback only (ADR-0031): another address is refused at start unless remote use is allowed with a token. */
class StartupTest {

    @Test
    void loopbackAddressesPassTheCheck() {
        for (String address : new String[]{"127.0.0.1", "localhost", "::1", "127.0.0.2"}) {
            SecurityStartupCheck.check(address, false, false);
        }
    }

    @Test
    void anotherAddressIsRefusedUnlessRemoteUseIsAllowedWithAToken() {
        for (String address : new String[]{"0.0.0.0", "192.168.1.5", "example.org", "", null}) {
            assertThatThrownBy(() -> SecurityStartupCheck.check(address, false, true)).as(String.valueOf(address))
                    .isInstanceOf(IllegalStateException.class).hasMessageContaining("loopback only")
                    .hasMessageContaining("workbench.allow-remote=true");
            assertThatThrownBy(() -> SecurityStartupCheck.check(address, true, false))
                    .isInstanceOf(IllegalStateException.class).hasMessageContaining("fixed access token");
            SecurityStartupCheck.check(address, true, true);
        }
    }

    @Test
    void theApplicationDoesNotStartOnAnAddressThatIsNotLoopback(@TempDir Path workspace) {
        // as arguments: they win over the application.yml that sets the loopback address
        assertThatThrownBy(() -> new SpringApplicationBuilder(WorkbenchApplication.class)
                .run("--server.address=0.0.0.0", "--server.port=0", "--workbench.workspace=" + workspace))
                .hasStackTraceContaining("The workbench is a local tool and listens on loopback only");
    }

    @Test
    void remoteUseStartsWithAFixedToken(@TempDir Path workspace) {
        try (ConfigurableApplicationContext context = new SpringApplicationBuilder(WorkbenchApplication.class)
                .run("--server.address=0.0.0.0", "--server.port=0", "--workbench.allow-remote=true",
                        "--workbench.token=a-fixed-token-123", "--workbench.workspace=" + workspace)) {
            assertThat(context.isRunning()).isTrue();
        }
    }

    @Test
    void theWorkspaceOptionIsAnAlias() {
        assertThat(WorkbenchApplication.translate(new String[]{"--workspace=/tmp/ws", "--server.port=1"}))
                .containsExactly("--workbench.workspace=/tmp/ws", "--server.port=1");
    }
}
