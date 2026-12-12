package dev.specbinder.examples.goingfurther.localization.narrative;

import dev.specbinder.annotations.Gherkin2JUnit;

/**
 * Marker class for an English spec that opens with {@code Narrative:}; the step methods live in CheckoutNarrativeTest.
 * <p>
 * {@code Narrative} and {@code User Story} are English words for Feature that SpecBinder accepts out of the box, next
 * to {@code Feature}, {@code Ability} and {@code Business Need}, so the marker needs no options. The generated class
 * keeps that word in its display name, {@code @DisplayName("Narrative: Pay by card at checkout")}.
 * <p>
 * No path in @Gherkin2JUnit — the processor discovers the co-located CheckoutNarrative.specb in this package by
 * convention.
 */
@Gherkin2JUnit
public abstract class CheckoutNarrative {
}
