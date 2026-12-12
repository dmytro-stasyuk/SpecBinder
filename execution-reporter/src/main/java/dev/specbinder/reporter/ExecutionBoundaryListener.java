package dev.specbinder.reporter;

/**
 * SPI for observing SpecBinder execution boundaries — the run of a spec file, each spec in it,
 * rule, scenario, and step — as they happen at runtime, in strict nesting order.
 * <p>
 * {@link SpecBinderReporter} already brackets every level while it captures its JSON report:
 * the spec test — one test class's run of a spec file — via the test class's
 * {@code beforeAll}/{@code afterAll}; each spec via the class it was generated into (the test
 * class itself for a file holding one spec, a {@code @Nested} class of it for each spec of a file
 * holding several); rule via each Rule's {@code @Nested} class; scenario via
 * {@code beforeEach}/{@code afterEach}; and step via its ByteBuddy interception hooks.
 * Implementations registered through
 * {@link SpecBinderReporter#addBoundaryListener(ExecutionBoundaryListener)} receive those
 * boundaries without the reporter taking on any dependency of its own — the intended consumer
 * is an external adapter (e.g. one that maps boundaries onto Playwright's
 * {@code tracing.group()} / {@code tracing.groupEnd()} so a captured trace timeline reads
 * like the spec file).
 * <p>
 * <strong>Ordering &amp; nesting.</strong> For a given run the callbacks fire in strict
 * last-in-first-out order, so an implementation can safely maintain a group/frame stack:
 * <pre>
 *   specTestStarted
 *     specStarted                   (once for each spec of the file, a file holding one spec included)
 *       ruleStarted                 (only for scenarios under a Gherkin Rule)
 *         scenarioStarted
 *           stepStarted / stepFinished   (background steps first, then scenario steps)
 *         scenarioFinished
 *       ruleFinished
 *     specFinished
 *   specTestFinished
 * </pre>
 * Every {@code *Started} is paired with exactly one {@code *Finished}, including when a step,
 * scenario, or rule fails or is aborted — so a stack of open groups always unwinds cleanly.
 * <p>
 * <strong>Threading.</strong> Callbacks fire on the thread executing the test. The reporter
 * does not serialize them across threads, so an implementation shared by tests that run in
 * parallel must key any per-run state (such as the target browser context) by thread or by
 * the run it belongs to. The step callbacks are static-hook driven and carry no owning
 * spec/rule/scenario identity; an implementation that needs it should track it from the
 * enclosing {@code scenarioStarted}/{@code ruleStarted}/{@code specStarted} events.
 * <p>
 * All methods are {@code default} no-ops so implementations override only what they need.
 * A listener that throws is logged and skipped by the reporter; it never fails the test run
 * or corrupts the JSON report.
 */
public interface ExecutionBoundaryListener {

    /**
     * Reserved {@link org.junit.jupiter.api.TestReporter#publishEntry publishEntry} key under which a
     * boundary adapter records a per-step Playwright trace-chunk zip path onto the running step (via
     * {@link SpecBinderReporter#recordPublishedEntry}). It surfaces in the JSON report on
     * {@code StepReport.publishedReporterEntries}; tooling that consumes the report — notably the
     * SpecBinder IntelliJ plugin — keys off this exact name to find a step's trace. Defined here so the
     * producing adapter and the consuming tool share one authoritative constant rather than duplicating a
     * magic string across repositories.
     */
    String PLAYWRIGHT_TRACE_ENTRY_KEY = "specbinder.playwright.trace";

    /** A test class began its run of a spec file. */
    default void specTestStarted(SpecTestBoundary specTest) {
    }

    /** A test class finished its run of a spec file. */
    default void specTestFinished(SpecTestBoundary specTest) {
    }

    /** A spec of the file — a Feature, or one of its synonyms such as Ability — began executing. */
    default void specStarted(SpecBoundary spec) {
    }

    /** A spec of the file finished executing. */
    default void specFinished(SpecBoundary spec) {
    }

    /** A Gherkin Rule (a {@code @Nested} class) began executing. */
    default void ruleStarted(RuleBoundary rule) {
    }

    /** A Gherkin Rule finished executing. */
    default void ruleFinished(RuleBoundary rule) {
    }

    /**
     * A scenario began executing. Fires once per {@code @Test} method, and once per row of a
     * Scenario Outline (each parameterized invocation is its own scenario boundary).
     */
    default void scenarioStarted(ScenarioBoundary scenario) {
    }

    /** A scenario finished executing. */
    default void scenarioFinished(ScenarioBoundary scenario) {
    }

    /** A step method began executing (fires for both background and scenario steps). */
    default void stepStarted(StepBoundary step) {
    }

    /** A step method finished executing, carrying its outcome in {@link StepBoundary#status()}. */
    default void stepFinished(StepBoundary step) {
    }

    /**
     * Spec-test payload: one test class's run of a spec file.
     *
     * @param testClass      the test class JUnit ran
     * @param sourceFilePath the spec file path recorded on the generated class
     */
    record SpecTestBoundary(Class<?> testClass, String sourceFilePath) {
    }

    /**
     * Spec-boundary payload.
     *
     * @param id          the spec's id, as its entry in the JSON report has it: the test class for a file holding
     *                    one spec, the class the spec was generated into for a file holding several
     *                    (e.g. {@code pkg.OrdersTest$Ability_2})
     * @param displayName the spec's title, its keyword included (e.g. {@code "Ability: Refunds"})
     */
    record SpecBoundary(String id, String displayName) {
    }

    /**
     * Rule-boundary payload.
     *
     * @param displayName the Gherkin Rule title
     */
    record RuleBoundary(String displayName) {
    }

    /**
     * Scenario-boundary payload.
     *
     * @param displayName     the scenario (or example-row) display name
     * @param testMethodName  the generated JUnit test method name — already rule-qualified and unique
     *                        within the test class (e.g. {@code "rule_1_scenario_2"}), so it needs no
     *                        separate rule segment; {@code null} if no test method is resolvable
     * @param exampleRowIndex the 1-based row number for a Scenario Outline invocation, or {@code null}
     *                        for a plain scenario — disambiguates rows that share {@code testMethodName}
     */
    record ScenarioBoundary(String displayName, String testMethodName, Integer exampleRowIndex) {
    }

    /**
     * Step-boundary payload.
     *
     * @param methodName the generated step method name (e.g. {@code iAddAnItemToTheCart}),
     *                   always present — a stable identity and fallback label
     * @param text       the verbatim Gherkin step line including its keyword (e.g.
     *                   {@code "Given I add an item to the cart"}), resolved from the spec at
     *                   scenario start. {@code null} only when it can't be resolved — the spec
     *                   isn't on the classpath, or the scenario carries no {@code @ScenarioHash}
     *                   integrity anchor, or its hash no longer matches the spec (drift). For a
     *                   Scenario Outline the text is the template line with {@code <>}
     *                   placeholders intact.
     * @param status     the step outcome — {@code null} on {@link #stepStarted}, set on
     *                   {@link #stepFinished}
     */
    record StepBoundary(String methodName, String text, Status status) {
    }
}
