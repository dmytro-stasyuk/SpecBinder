package dev.specbinder.examples.commonusecases.enumrefinement;

import dev.specbinder.annotations.Gherkin2JUnit;

import java.util.List;

/**
 * The generator initially produces the ProductsParam record with a String category,
 * together with the abstract step method that receives it. Both are moved here
 * from the generated class and the type is refined to a Category enum: the
 * generator detects them and uses them instead of generating its own.
 *
 * If someone adds a row with an invalid category (e.g. "furniture"),
 * the generated code will try Category.furniture — causing a COMPILER ERROR.
 *
 * No path in @Gherkin2JUnit — the processor discovers the co-located
 * ShoppingCart.specb in this package by convention.
 */
@Gherkin2JUnit
public abstract class ShoppingCartFeature {

    /**
     * Enum constraining the allowed category values.
     * Adding a product with a category not in this enum causes a compilation error.
     */
    public enum Category { electronics, grocery, sports }

    /**
     * Refined Param record — moved from the generated code into the marker class.
     * The category component is now an enum instead of String.
     */
    public record ProductsParam(String name, Integer qty, Double unitPrice, Category category) {
    }

    /**
     * Step declaration moved from the generated code along with ProductsParam, so the
     * refined type and the step that receives it live side by side. It stays abstract —
     * the concrete test class implements it like any other step.
     */
    public abstract void myCartContainsTheFollowingProducts(List<ProductsParam> products);

    /**
     * Step declaration moved from the generated code with its quoted parameter refined
     * from String to Category. The generator passes the quoted value as an enum constant,
     * so a category the enum doesn't know is a compiler error here too.
     */
    public abstract void iFilterByCategory$p1(Category category);
}
