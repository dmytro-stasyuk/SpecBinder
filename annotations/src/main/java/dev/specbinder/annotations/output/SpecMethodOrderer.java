package dev.specbinder.annotations.output;

import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;

import java.util.Optional;

/**
 * Orders the scenarios of a generated nested class — a Rule, or a spec in a file holding several — in the order of
 * the spec file, and lets them run the way the scenarios around them do.
 * <p>
 * The generator numbers each scenario with {@link Order} and the class orders them by that number, exactly as
 * {@link MethodOrderer.OrderAnnotation} does. JUnit's orderer, though, also makes the class run its scenarios one at
 * a time unless the class itself carries {@code @Execution(CONCURRENT)}, and a nested class never inherits that from
 * the marker, the way the top-level generated class does. This orderer leaves that choice to the class around it: a
 * Rule's scenarios run at the same time exactly when its spec's do, wherever {@link Execution} is written — on the
 * marker, on a class or interface above it, or on the test class that extends the generated one.
 * <p>
 * The top-level generated class keeps JUnit's orderer, so a project that turns parallel runs on for every test in
 * its JUnit settings, without {@link Execution}, still runs each spec's scenarios one at a time.
 */
public class SpecMethodOrderer extends MethodOrderer.OrderAnnotation {

    /**
     * Creates the orderer. JUnit creates it through this constructor when it reads
     * {@code @TestMethodOrder(SpecMethodOrderer.class)}.
     */
    public SpecMethodOrderer() {
    }

    /**
     * Sets no execution mode of its own, so the class's scenarios take the mode of the class around it.
     */
    @Override
    public Optional<ExecutionMode> getDefaultExecutionMode() {
        return Optional.empty();
    }
}
