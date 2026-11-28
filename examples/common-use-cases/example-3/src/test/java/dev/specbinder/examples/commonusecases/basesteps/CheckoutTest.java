package dev.specbinder.examples.commonusecases.basesteps;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Concrete test for the Checkout feature. It implements only the
 * checkout-specific steps — the cart setup steps are inherited from
 * {@link BaseShopSteps}, exactly as in {@link ShoppingCartTest}, and the
 * {@code subtotal()} helper is reused here too. The expected order total
 * "37.50" ends in a zero, so it arrives as a BigDecimal.
 */
public class CheckoutTest extends CheckoutScenarios {

    private double orderTotal;

    @Override
    public void iCheckOut() {
        orderTotal = subtotal();
    }

    @Override
    public void theOrderTotalShouldBe$p1(BigDecimal expectedTotal) {
        assertEquals(expectedTotal.doubleValue(), orderTotal, 0.001);
    }
}
