package fr.ynov.shop.catalog;

import fr.ynov.shop.catalog.v1.Category;
import fr.ynov.shop.catalog.v1.Product;
import fr.ynov.shop.common.v1.Money;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Repository;

/** Referentiel en memoire, charge avec les donnees initiales du TP. */
@Repository
public class ProductRepository {

    private final Map<String, Product> products = new LinkedHashMap<>();

    public ProductRepository() {
        add("BOOK-001", "Clean Architecture", "Robert C. Martin", Category.CATEGORY_BOOK, 3290);
        add("BOOK-002", "Designing Data-Intensive Applications", "Martin Kleppmann", Category.CATEGORY_BOOK, 4590);
        add("ELEC-001", "Clavier mécanique", "Clavier mécanique switches bruns", Category.CATEGORY_ELECTRONICS, 8990);
        add("ELEC-002", "Souris sans fil", "Souris sans fil 2,4 GHz", Category.CATEGORY_ELECTRONICS, 2990);
        add("CLOT-001", "Sweat gRPC", "Sweat à capuche logo gRPC", Category.CATEGORY_CLOTHING, 3900);
    }

    private void add(String sku, String name, String description, Category category, long cents) {
        products.put(sku, Product.newBuilder()
                .setSku(sku)
                .setName(name)
                .setDescription(description)
                .setCategory(category)
                .setPrice(Money.newBuilder().setCurrency("EUR").setAmountMinor(cents))
                .build());
    }

    public Optional<Product> findBySku(String sku) {
        return Optional.ofNullable(products.get(sku));
    }

    public Collection<Product> findAll() {
        return Collections.unmodifiableCollection(products.values());
    }
}
