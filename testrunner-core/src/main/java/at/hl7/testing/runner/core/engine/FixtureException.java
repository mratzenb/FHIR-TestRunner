package at.hl7.testing.runner.core.engine;

/** A fixture could not be created on the server. */
final class FixtureException extends TestScriptException {

    private final String fixtureId;
    private final String requestId;

    /** @param requestId the request that failed, {@code null} if none was sent */
    FixtureException(String message, Throwable cause, String fixtureId, String requestId) {
        super(message, cause);
        this.fixtureId = fixtureId;
        this.requestId = requestId;
    }

    String fixtureId() {
        return fixtureId;
    }

    String requestId() {
        return requestId;
    }
}
