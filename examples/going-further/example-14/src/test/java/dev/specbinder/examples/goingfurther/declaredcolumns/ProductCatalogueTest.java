package dev.specbinder.examples.goingfurther.declaredcolumns;

import dev.specbinder.examples.goingfurther.declaredcolumns.ProductCatalogue.Product;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Concrete test class implementing the steps against {@link ProductCatalogue}.
 * <p>
 * All four steps share {@code ProductsParam}, and each table fills only some of its columns. A column a table leaves
 * out is {@code null} in its rows, as is a blank cell, so the rows' values alone can't tell "not mentioned" from
 * "must be null". {@code declaredFieldNames()} can: it names the fields the row's table declared, in column order.
 */
public class ProductCatalogueTest extends ProductCatalogueScenarios {

    private final ProductCatalogue catalogue = new ProductCatalogue();

    @Override
    public void theCatalogueHoldsTheseProducts(List<ProductsParam> products) {
        products.forEach(product -> catalogue.save(
                new Product(product.name(), product.price(), product.stock(), product.description())));
    }

    @Override
    public void theWarehouseDeliversTheseProducts(List<ProductsParam> deliveries) {
        deliveries.forEach(delivery -> catalogue.deliver(delivery.name(), delivery.stock()));
    }

    /**
     * Changes only the fields each row declares: a blank cell leaves its field as it is, while a cell written
     * {@code null} or {@code ""} sets it to that.
     */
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

    /**
     * Compares each listed product with its row on the fields the row declares and no others, so a column the table
     * leaves out, or a blank cell, is not checked.
     */
    @Override
    public void theCatalogueShouldHoldTheseProducts(List<ProductsParam> expectedProducts) {
        for (ProductsParam expected : expectedProducts) {
            assertThat(catalogue.find(expected.name()))
                    .usingRecursiveComparison()
                    .comparingOnlyFields(expected.declaredFieldNames())
                    .isEqualTo(expected);
        }
    }
}
