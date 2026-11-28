package dev.specbinder.examples.goingfurther.reporter;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Tiny in-memory shopping cart used by the example's step implementations.
 * Tracks a single subtotal in cents precision — adding an item adds {@code price × quantity}; applying
 * a known discount code reduces the subtotal by a percentage; unknown codes are no-ops.
 */
public class Cart {

    private static final BigDecimal SAVE10_FACTOR = new BigDecimal("0.9");

    private BigDecimal subtotal = new BigDecimal("0.00");

    public void setSubtotal(BigDecimal subtotal) {
        this.subtotal = inCents(subtotal);
    }

    public BigDecimal subtotal() {
        return subtotal;
    }

    public void addItem(BigDecimal unitPrice, int quantity) {
        subtotal = inCents(subtotal.add(unitPrice.multiply(BigDecimal.valueOf(quantity))));
    }

    public void applyDiscountCode(String code) {
        if ("SAVE10".equals(code)) {
            subtotal = inCents(subtotal.multiply(SAVE10_FACTOR));
        }
        // any other code: no effect
    }

    private static BigDecimal inCents(BigDecimal amount) {
        return amount.setScale(2, RoundingMode.HALF_UP);
    }
}
