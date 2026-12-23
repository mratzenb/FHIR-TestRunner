package at.hl7.testing.runner.workbench.web.security;

import jakarta.annotation.Nonnull;
import jakarta.annotation.Nullable;

import java.net.InetAddress;
import java.net.UnknownHostException;

/**
 * The rule of ADR-0031 that the server listens on loopback: another address is refused at start unless
 * {@code workbench.allow-remote=true} and an access token is set – the workbench never terminates TLS itself, so remote
 * use means a proxy that does.
 */
public final class SecurityStartupCheck {

    private SecurityStartupCheck() {
    }

    /**
     * @param address     {@code server.address}; none or blank means every interface
     * @param allowRemote {@code workbench.allow-remote}
     * @param tokenSet    whether {@code workbench.token} is set
     * @throws IllegalStateException if the address is not loopback and remote use is not allowed with a token
     */
    public static void check(@Nullable String address, boolean allowRemote, boolean tokenSet) {
        if (isLoopback(address)) {
            return;
        }
        String shown = address == null || address.isBlank() ? "every interface" : address;
        if (!allowRemote) {
            throw new IllegalStateException("The workbench is a local tool and listens on loopback only, but"
                    + " server.address is " + shown + ". Remote use is a deliberate act: set workbench.allow-remote=true"
                    + " and workbench.token, and put a proxy that terminates TLS in front (ADR-0031)");
        }
        if (!tokenSet) {
            throw new IllegalStateException("workbench.allow-remote=true needs a fixed access token: set"
                    + " workbench.token (ADR-0031)");
        }
    }

    private static boolean isLoopback(String address) {
        if (address == null || address.isBlank()) {
            return false;
        }
        try {
            return InetAddress.getByName(address).isLoopbackAddress();
        } catch (UnknownHostException e) {
            return false;
        }
    }
}
