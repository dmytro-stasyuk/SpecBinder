package dev.specbinder.examples.goingfurther.severalspecs;

import dev.specbinder.annotations.Gherkin2JUnit;
import dev.specbinder.annotations.Gherkin2JUnitOptions;

import static dev.specbinder.annotations.Gherkin2JUnitOptions.EMPTY_ELEMENT_BEHAVIOUR.ABORT;

/**
 * Marker class for Library.specb, which holds three specs — the Features "Borrowing books", "Returning books" and
 * "Reserving books". The step methods live in LibraryTest.
 * <p>
 * No option is needed for several specs in one file: each spec becomes a {@code @Nested} class of the one generated
 * class, LibraryScenarios. {@code emptySpecBehavior = ABORT} is only for "Reserving books", which has no scenarios
 * yet: its placeholder test is reported as aborted rather than failed, so the build passes while the spec is a draft.
 * <p>
 * No path in @Gherkin2JUnit — the processor discovers the co-located Library.specb in this package by convention.
 */
@Gherkin2JUnit
@Gherkin2JUnitOptions(emptySpecBehavior = ABORT)
public abstract class LibrarySpecs {
}
