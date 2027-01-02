package dev.specbinder.examples.goingfurther.declaredcolumns;

import dev.specbinder.annotations.Gherkin2JUnit;
import dev.specbinder.annotations.Gherkin2JUnitOptions;

/**
 * Marker class for the ProductCatalogue spec; the step methods live in ProductCatalogueTest.
 * <p>
 * {@code captureDeclaredDataTableColumns = true} makes each generated row type a class implementing
 * {@code DeclaredColumns}, and chains {@code .declaredFieldNames(...)} onto every row built from a data table, naming
 * the fields its cells fill.
 * <p>
 * No path in @Gherkin2JUnit — the processor discovers the co-located ProductCatalogue.specb in this package by
 * convention.
 */
@Gherkin2JUnit
@Gherkin2JUnitOptions(captureDeclaredDataTableColumns = true)
public abstract class ProductCatalogueFeature {
}
