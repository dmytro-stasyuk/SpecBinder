# Example 1: Data Tables (LIST_OF_OBJECT_PARAMS)

Demonstrates the default data table mode where Gherkin data tables generate type-safe records with typed accessors — no Cucumber dependency required.

## What this demonstrates

- Data tables generate `Param` records (named after the last word of the step text + `Param`)
- Column headers become typed record components with automatic type inference
- Type inference per column: `Integer`, `Double`, `BigDecimal` (for a decimal ending in a zero, like `12.50`), `Boolean`, `String`, etc.
- Readable column headers (e.g. `unit price`) are sanitized to Java component names (`unitPrice`)
- Rows become `new ParamType(...)` calls inside `List.of(...)`
- Multiple data tables in the same feature produce separate records

## Generated record example

For the step `Given my cart contains the following products:`, the generator produces:

```java
public record ProductsParam(String name, Integer qty, BigDecimal unitPrice, Boolean inStock) {
}
```

## Generated step method and call site

```java
// Abstract step method in the generated class
public abstract void myCartContainsTheFollowingProducts(List<ProductsParam> products);

// Call site in @BeforeEach
myCartContainsTheFollowingProducts(
        List.of(
                new ProductsParam("Wireless Headphones", 1, new BigDecimal("59.99"), true),
                new ProductsParam("Coffee Beans 1kg", 3, new BigDecimal("12.50"), true),
                new ProductsParam("USB-C Cable", 2, new BigDecimal("8.99"), false)
        ));
```

## Files

| File | Purpose |
|------|---------|
| `src/test/java/.../ShoppingCart.specb` | Feature with multiple data tables of varying shapes |
| `src/test/java/.../ShoppingCartFeature.java` | Marker class with bare `@Gherkin2JUnit` — discovers the co-located spec by convention |
| `src/test/java/.../ShoppingCartTest.java` | Concrete subclass implementing the step methods with assertions |

## Class hierarchy

```
ShoppingCartFeature.java          (marker class, @Gherkin2JUnit)
  └→ ShoppingCartScenarios.java   (generated, abstract, contains the Param records and @Test methods)
      └→ ShoppingCartTest.java    (your concrete class, implements step methods)
```

## Key points

- Each unique data table shape generates its own `Param` record
- The record name is derived from the last word before the colon in the step text
- Rows are read through the record accessors (`name()`, not `getName()`), and rows holding the same values are equal
- No Cucumber dependency — plain Java records
- The concrete `ShoppingCartTest` reads table rows through the typed accessors — `product.qty()` is an `Integer`,
  `product.inStock()` a `Boolean` — with no string parsing
