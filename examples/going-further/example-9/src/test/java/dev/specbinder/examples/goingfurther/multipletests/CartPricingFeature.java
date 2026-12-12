package dev.specbinder.examples.goingfurther.multipletests;

import dev.specbinder.annotations.Gherkin2JUnit;
import dev.specbinder.annotations.Gherkin2JUnitOptions;

/**
 * One behavioural contract. Each concrete test implements these steps at its own application layer.
 * SpecBinder generates the abstract CartPricingScenarios class; all three tests inherit its scenarios.
 * <p>
 * {@code enableExecutionReports = true} registers the execution reporter on CartPricingScenarios, so each concrete
 * test class writes an execution report of its own.
 * <p>
 * No path in @Gherkin2JUnit — the processor discovers the co-located CartPricing.specb in this
 * package by convention.
 */
@Gherkin2JUnit
@Gherkin2JUnitOptions(enableExecutionReports = true, descriptionAsAnnotation = true)
public abstract class CartPricingFeature {
    public abstract void aCartHolding$p1ItemsPriced$p2(Integer quantity, String unitPrice);

    public abstract void aDiscountOf$p1PercentIsApplied(Integer percent);

    public abstract void theCartTotalShouldBe$p1(String expected);
}
