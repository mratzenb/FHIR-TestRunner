package at.hl7.testing.runner.workbench.generator;

/** Thrown by {@link GenerationContext#checkCancelled()}: the author cancelled, or a time limit ran out. */
public final class GenerationCancelledException extends GenerationException {

    public GenerationCancelledException() {
        super("The generation was cancelled");
    }
}
