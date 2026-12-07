package at.hl7.testing.runner.lab;

import at.hl7.testing.runner.core.model.FhirVersion;

import java.util.Arrays;
import java.util.List;

/**
 * Starts, stops and checks the lab servers; the IDEA run configurations "Lab: HAPI up", "down", "reset" and "status"
 * call it with {@code up}, {@code down}, {@code reset} and {@code status}. Without further arguments the command is for
 * every version of {@link LabVersions#enabled()}; {@code up R5} or {@code down R4,R5} names the versions.
 */
public final class LabServerMain {

    private LabServerMain() {
    }

    public static void main(String[] args) {
        String command = args.length == 0 ? "up" : args[0];
        List<FhirVersion> versions = args.length > 1
                ? LabVersions.parse(String.join(",", Arrays.copyOfRange(args, 1, args.length)))
                : LabVersions.enabled();
        switch (command) {
            case "up" -> LabServer.up(versions);
            case "down" -> LabServer.down(versions);
            case "reset" -> {
                LabServer.down(versions);
                LabServer.up(versions);
            }
            case "status" -> LabServer.status(versions);
            default -> {
                System.err.println("Unknown command '" + command + "'; use up, down, reset or status, optionally"
                        + " followed by the versions (R4, R5)");
                System.exit(2);
            }
        }
    }
}
