package at.hl7.testing.runner.lab;

/**
 * Starts, stops and checks the lab server; the IDEA run configurations "Lab: HAPI up", "down", "reset" and "status"
 * call it with {@code up}, {@code down}, {@code reset} and {@code status}.
 */
public final class LabServerMain {

    private LabServerMain() {
    }

    public static void main(String[] args) {
        String command = args.length == 0 ? "up" : args[0];
        switch (command) {
            case "up" -> LabServer.up();
            case "down" -> LabServer.down();
            case "reset" -> {
                LabServer.down();
                LabServer.up();
            }
            case "status" -> LabServer.status();
            default -> {
                System.err.println("Unknown command '" + command + "'; use up, down, reset or status");
                System.exit(2);
            }
        }
    }
}
