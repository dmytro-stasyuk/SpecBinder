# Example 14: Rows Naming Their Declared Fields (`captureDeclaredDataTableColumns`)

Demonstrates **rows that name the fields their table declares**. Steps whose text ends with the same word share one
`Param` type, and each of their tables fills only some of its columns. A column a table leaves out is `null` in that
table's rows, and so is a blank cell, so a row's values alone can't tell "not mentioned" from "must be null". With
`captureDeclaredDataTableColumns = true`, each row also carries the names of the fields its table declared, so a step
can check or change just those fields.

## What this demonstrates

- Four steps sharing `ProductsParam`, each table with its own columns
- A check comparing each product with its row on the declared fields only, with AssertJ's `comparingOnlyFields(...)`
- An update changing only the declared fields, so a blank cell leaves its field as it is
- A cell written `null` or `""` counting as declared, with the value `null` or an empty string; a blank cell does not

## The problem

`the catalogue should hold these products:` checks stock in one scenario and descriptions in another, with different
columns each time, but always receives `ProductsParam` with all four fields. Without the declared fields, a check has
to guess which of them to compare, for example by skipping every `null` field — and then it can't check that a field
*is* `null`. [Example 12](../example-12) compares only the fields a row gives, field by field, for the same reason.

## How the rows are generated

With the option on, the generated `ProductsParam` is a class rather than a record. It has the same constructor and
accessors, and `equals`, `hashCode` and `toString` cover the values only. It implements `DeclaredColumns`, which keeps
the declared field names in a transient field:

```java
public static final class ProductsParam implements DeclaredColumns<ProductsParam> {
    private final String name;

    private final BigDecimal price;

    private final Integer stock;

    private final String description;

    private transient String[] declaredFieldNames;

    // constructor and accessors as the record would have them; equals, hashCode and toString over the values

    @Override
    public String[] declaredFieldNames() {
        return declaredFieldNames == null ? null : declaredFieldNames.clone();
    }

    @Override
    public ProductsParam declaredFieldNames(String... declaredFieldNames) {
        this.declaredFieldNames = declaredFieldNames.clone();
        return this;
    }
}
```

Each row built from a table names the fields its cells fill, in column order. The names are fixed when the code is
generated, so they're plain literals:

```java
/*
 * Then the catalogue should hold these products:
 *   | name                | price | description |
 *   | Wireless Headphones | 59.99 |             |
 *   | Coffee Beans 1kg    |       | ""          |
 *   | USB-C Cable         | 8.99  | null        |
 */
theCatalogueShouldHoldTheseProducts(
        List.of(
                new ProductsParam(
                        "Wireless Headphones",
                        new BigDecimal("59.99"),
                        null,
                        null
                ).declaredFieldNames("name", "price"),
                new ProductsParam(
                        "Coffee Beans 1kg",
                        null,
                        null,
                        ""
                ).declaredFieldNames("name", "description"),
                new ProductsParam(
                        "USB-C Cable",
                        new BigDecimal("8.99"),
                        null,
                        null
                ).declaredFieldNames("name", "price", "description")
        ));
```

## Checking only the declared fields

AssertJ's recursive comparison takes field names as strings, so the names go straight in. A field the table leaves
out, or a blank cell, is not compared:

```java
@Override
public void theCatalogueShouldHoldTheseProducts(List<ProductsParam> expectedProducts) {
    for (ProductsParam expected : expectedProducts) {
        assertThat(catalogue.find(expected.name()))
                .usingRecursiveComparison()
                .comparingOnlyFields(expected.declaredFieldNames())
                .isEqualTo(expected);
    }
}
```

The names are Java field names — a column headed `unit price` gives `unitPrice` — so they match a domain class whose
fields are named alike, as `ProductCatalogue.Product` is here.

## Changing only the declared fields

```java
@Override
public void theShopUpdatesTheseProducts(List<ProductsParam> changes) {
    for (ProductsParam change : changes) {
        Product product = catalogue.find(change.name());
        for (String field : change.declaredFieldNames()) {
            product = switch (field) {
                case "name" -> product;
                case "price" -> product.withPrice(change.price());
                case "stock" -> product.withStock(change.stock());
                case "description" -> product.withDescription(change.description());
                default -> throw new IllegalArgumentException("No product field named " + field);
            };
        }
        catalogue.save(product);
    }
}
```

## `null`, `""` and blank cells

| Cell | Value passed | Declared |
|------|--------------|----------|
| a value | the value | yes |
| `null` | `null` | yes |
| `""` | an empty string | yes |
| `"null"` | the text `null` | yes |
| blank, or a column the table leaves out | `null` | no |

These cells work the same whether or not the option is on; the option only adds the names. In a `Scenario Outline`, a
cell holding a placeholder is declared whatever value each example gives it.

## The marker class

```java
@Gherkin2JUnit
@Gherkin2JUnitOptions(captureDeclaredDataTableColumns = true)
public abstract class ProductCatalogueFeature {
}
```

The bare `@Gherkin2JUnit` discovers the co-located `ProductCatalogue.specb` by convention. A row class of your own gets
the names too, with the option on or off, when it implements `DeclaredColumns` and keeps the names in a transient
field.

## Class hierarchy

```
ProductCatalogueFeature.java          (marker, @Gherkin2JUnit + captureDeclaredDataTableColumns)
  └→ ProductCatalogueScenarios.java   (generated, abstract — ProductsParam is a class naming its declared fields)
      └→ ProductCatalogueTest.java    (your concrete class, implements the steps — the class JUnit runs)
```

## Files

| File | Purpose |
|------|---------|
| `src/test/java/.../ProductCatalogue.specb` | The spec: four steps sharing `ProductsParam`, with their own columns |
| `src/test/java/.../ProductCatalogueFeature.java` | Marker class turning on `captureDeclaredDataTableColumns` |
| `src/test/java/.../ProductCatalogueTest.java` | Concrete test checking and changing just the declared fields |
| `src/main/java/.../ProductCatalogue.java` | Tiny in-memory product catalogue |
| `pom.xml` | AssertJ dependency; enables test execution |

## Run it

With Java 17 or newer, from the repository root:

```bash
./mvnw -pl examples/going-further/example-14 -am test
```

All **3 scenarios should pass**. A failure fails the build. The generated class is in
`target/generated-test-sources/test-annotations/`.
