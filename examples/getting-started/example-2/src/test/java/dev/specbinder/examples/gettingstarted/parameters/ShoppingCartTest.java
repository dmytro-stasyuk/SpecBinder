package dev.specbinder.examples.gettingstarted.parameters;

import specs.ShoppingCartScenarios;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Concrete test class that extends the generated abstract class and
 * implements each abstract step method. The quoted values from the spec
 * arrive already typed — String, Integer, BigDecimal, Double, Boolean,
 * Character — so the step code works with them directly, with no parsing.
 * A unit price is a BigDecimal because one of them, "15.50", ends in a zero,
 * which a Double would drop; the subtotal "179.97" stays a Double.
 */
public class ShoppingCartTest extends ShoppingCartScenarios {

    private int quantity;
    private BigDecimal unitPrice;
    private boolean discountApplied;
    private char discountBadge;

    @Override
    public void myCartContains$p1WithQuantity$p2AndUnitPrice$p3(String name, Integer quantity, BigDecimal unitPrice) {
        this.quantity = quantity;
        this.unitPrice = unitPrice;
    }

    @Override
    public void iChangeTheQuantityTo$p1(Integer newQuantity) {
        quantity = newQuantity;
    }

    @Override
    public void theCartSubtotalShouldBe$p1(Double expectedSubtotal) {
        assertEquals(expectedSubtotal, unitPrice.multiply(BigDecimal.valueOf(quantity)).doubleValue(), 0.001);
    }

    @Override
    public void theDiscountAppliedIs$p1(Boolean applied) {
        discountApplied = applied;
    }

    @Override
    public void iViewTheCartSummary() {
        discountBadge = discountApplied ? 'Y' : 'N';
    }

    @Override
    public void theDiscountBadgeShows$p1(Character expectedBadge) {
        assertEquals(expectedBadge, discountBadge);
    }
}
