package dev.specbinder.examples.gettingstarted.tags;

import specs.ShoppingCartScenarios;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Concrete test class that extends the generated abstract class and
 * implements each abstract step method. No tags are needed here: the
 * feature-level @Tag annotations are inherited from the generated class,
 * and the scenario and rule tags stay on the inherited @Test methods and
 * @Nested classes — so tag filtering selects tests from this class as is.
 */
public class ShoppingCartTest extends ShoppingCartScenarios {

    private static final BigDecimal FREE_SHIPPING_THRESHOLD = new BigDecimal("50.00");
    private static final BigDecimal SHIPPING_COST = new BigDecimal("5.99");
    private static final Map<String, Integer> ACTIVE_DISCOUNT_CODES = Map.of("SAVE10", 10);

    private BigDecimal subtotal = BigDecimal.ZERO;
    private boolean empty = true;
    private String display;
    private String banner;

    @Override
    public void iHaveAnEmptyShoppingCart() {
        subtotal = BigDecimal.ZERO;
        empty = true;
    }

    @Override
    public void myCartSubtotalIs$p1(BigDecimal amount) {
        subtotal = amount;
        empty = false;
    }

    @Override
    public void iViewTheCart() {
        if (empty) {
            display = "Your cart is empty";
            return;
        }
        banner = subtotal.compareTo(FREE_SHIPPING_THRESHOLD) >= 0
                ? "Free shipping"
                : "Shipping: " + SHIPPING_COST;
    }

    @Override
    public void iApplyDiscountCode$p1(String code) {
        int percentage = ACTIVE_DISCOUNT_CODES.get(code);
        subtotal = subtotal.multiply(BigDecimal.valueOf(100 - percentage))
                .divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP);
    }

    @Override
    public void iShouldSee$p1(String expectedText) {
        assertEquals(expectedText, display);
    }

    @Override
    public void iShouldSeeThe$p1Banner(String expectedBanner) {
        assertEquals(expectedBanner, banner);
    }

    @Override
    public void theCartSubtotalShouldBe$p1(BigDecimal expectedSubtotal) {
        assertEquals(expectedSubtotal, subtotal);
    }
}
