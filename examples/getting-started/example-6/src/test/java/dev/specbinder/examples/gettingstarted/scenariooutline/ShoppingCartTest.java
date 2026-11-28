package dev.specbinder.examples.gettingstarted.scenariooutline;

import specs.ShoppingCartScenarios;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Concrete test class that extends the generated abstract class and
 * implements each abstract step method. Step methods of a Scenario Outline
 * are implemented exactly like any other step: the generated
 * @ParameterizedTest method passes each Examples row's values in as
 * arguments, so one implementation runs once per row.
 */
public class ShoppingCartTest extends ShoppingCartScenarios {

    private static final BigDecimal SMALL_ORDER_LIMIT = new BigDecimal("10.00");
    private static final BigDecimal SMALL_ORDER_SHIPPING_COST = new BigDecimal("8.99");
    private static final BigDecimal FREE_SHIPPING_THRESHOLD = new BigDecimal("50.00");
    private static final BigDecimal STANDARD_SHIPPING_COST = new BigDecimal("5.99");
    private static final BigDecimal NO_SHIPPING_COST = new BigDecimal("0.00");

    private CartItem item;
    private BigDecimal subtotal;
    private BigDecimal shippingCost;

    @Override
    public void myCartContains$p1WithQuantity$p2AndUnitPrice$p3(String name, Integer quantity, BigDecimal unitPrice) {
        item = new CartItem(name, quantity, unitPrice);
        subtotal = item.subtotal();
    }

    @Override
    public void iChangeTheQuantityTo$p1(Integer newQuantity) {
        item = new CartItem(item.name(), newQuantity, item.unitPrice());
        subtotal = item.subtotal();
    }

    @Override
    public void myCartSubtotalIs$p1(BigDecimal amount) {
        subtotal = amount;
    }

    @Override
    public void iViewTheShippingOptions() {
        if (subtotal.compareTo(SMALL_ORDER_LIMIT) <= 0) {
            shippingCost = SMALL_ORDER_SHIPPING_COST;
        } else if (subtotal.compareTo(FREE_SHIPPING_THRESHOLD) < 0) {
            shippingCost = STANDARD_SHIPPING_COST;
        } else {
            shippingCost = NO_SHIPPING_COST;
        }
    }

    @Override
    public void theCartSubtotalShouldBe$p1(BigDecimal expectedSubtotal) {
        assertEquals(expectedSubtotal, subtotal);
    }

    @Override
    public void theShippingCostShouldBe$p1(BigDecimal expectedShippingCost) {
        assertEquals(expectedShippingCost, shippingCost);
    }

    record CartItem(String name, int quantity, BigDecimal unitPrice) {

        BigDecimal subtotal() {
            return unitPrice.multiply(BigDecimal.valueOf(quantity));
        }
    }
}
