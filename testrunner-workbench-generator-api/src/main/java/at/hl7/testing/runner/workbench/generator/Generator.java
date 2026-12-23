package at.hl7.testing.runner.workbench.generator;

import jakarta.annotation.Nonnull;

import java.util.Map;

/**
 * A generator of TestScripts and the fixtures they refer to (ADR-0037, ADR-0034). The workbench's own generators and the
 * adapters of other projects' libraries implement it; an adapter is found with {@link java.util.ServiceLoader}, is on the
 * class path because the application was built with it, and is the only code that knows its library.
 *
 * <p>The workbench calls {@link #generate} on a thread of its own, with a time limit and limits on the number and size of
 * the artifacts, one generation at a time; interrupting the thread is part of cancelling. A generator does not
 * write files: the result is a set of artifacts the author sees, checks and saves.
 *
 * <p><b>Provisional</b> until the first external adapter has shipped.
 */
public interface Generator {

    /** What this generator is; the same object every time. */
    @Nonnull
    GeneratorInfo info();

    /**
     * Tells the generator its settings ({@code workbench.generators.<id>.*}: a path of a command, the URL of a service), once,
     * before the first generation. The default ignores them.
     *
     * @throws GenerationException if the settings cannot be used; the generator is then not offered
     */
    default void configure(@Nonnull Map<String, String> settings) {
    }

    /**
     * Generates. Must call {@link GenerationContext#checkCancelled()} first and between steps, report progress, stay within
     * the limits of the context and put into the result only what the request allowed: no credential, no URL of a server.
     *
     * @throws GenerationCancelledException if the context says it was cancelled
     * @throws GenerationException          if it cannot generate; the message tells the author what to change
     */
    @Nonnull
    GenerationResult generate(@Nonnull GenerationRequest request, @Nonnull GenerationContext context);
}
