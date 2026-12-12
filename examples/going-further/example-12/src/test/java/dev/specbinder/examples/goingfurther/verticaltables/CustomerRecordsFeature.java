package dev.specbinder.examples.goingfurther.verticaltables;

import dev.specbinder.annotations.Gherkin2JUnit;
import dev.specbinder.annotations.Gherkin2JUnitOptions;
import dev.specbinder.reporter.SpecBinderReporter;

/**
 * Marker class for the CustomerRecords spec; the step methods live in CustomerRecordsTest.
 * <p>
 * Vertical data tables need no option: a table whose first row opens with {@code !} is read vertically wherever it
 * is written. {@code enableCompositeSteps = true} is only for the "A customer moves house" scenario, whose sub-steps
 * read the values of a vertical table by name.
 * <p>
 * {@code enableExecutionReports = true} registers {@link SpecBinderReporter} on CustomerRecordsScenarios. It writes
 * the execution report, where a vertical table is recorded with the same data as the table written normally.
 * <p>
 * No path in @Gherkin2JUnit — the processor discovers the co-located CustomerRecords.specb in this package by
 * convention.
 */
@Gherkin2JUnit
@Gherkin2JUnitOptions(enableCompositeSteps = true, enableExecutionReports = true)
public abstract class CustomerRecordsFeature {
}
