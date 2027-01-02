package dev.specbinder.examples.goingfurther.declaredcolumns;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * A shop's product catalogue, kept in memory: each product is listed once, under its name, with a price, the stock in
 * the warehouse and a description.
 */
public class ProductCatalogue {

    /**
     * A product in the catalogue.
     *
     * @param name        name, which identifies the product
     * @param price       price
     * @param stock       units in the warehouse
     * @param description description, empty or {@code null} if the product has none
     */
    public record Product(String name, BigDecimal price, int stock, String description) {

        /** This product at another price. */
        public Product withPrice(BigDecimal price) {
            return new Product(name, price, stock, description);
        }

        /** This product with another stock. */
        public Product withStock(int stock) {
            return new Product(name, price, stock, description);
        }

        /** This product with another description. */
        public Product withDescription(String description) {
            return new Product(name, price, stock, description);
        }
    }

    private final Map<String, Product> products = new LinkedHashMap<>();

    /** Lists a product, or replaces the product listed under the same name. */
    public void save(Product product) {
        products.put(product.name(), product);
    }

    /** The product listed under this name. */
    public Product find(String name) {
        Product product = products.get(name);
        if (product == null) {
            throw new IllegalArgumentException("No product named " + name);
        }
        return product;
    }

    /** Adds the units a delivery brought to the product's stock. */
    public void deliver(String name, int units) {
        Product product = find(name);
        save(product.withStock(product.stock() + units));
    }
}
