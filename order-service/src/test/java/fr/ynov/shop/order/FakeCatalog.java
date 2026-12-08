package fr.ynov.shop.order;

import fr.ynov.shop.catalog.v1.CatalogServiceGrpc;
import fr.ynov.shop.catalog.v1.Category;
import fr.ynov.shop.catalog.v1.GetProductRequest;
import fr.ynov.shop.catalog.v1.Product;
import fr.ynov.shop.common.v1.Money;
import io.grpc.Status;
import io.grpc.stub.StreamObserver;
import java.time.Duration;
import java.util.Map;

/** Double du catalogue, heberge dans le serveur in-process des tests. */
class FakeCatalog extends CatalogServiceGrpc.CatalogServiceImplBase {

    private static final Map<String, Product> PRODUCTS = Map.of(
            "BOOK-001", product("BOOK-001", "Clean Architecture", 3290),
            "BOOK-002", product("BOOK-002", "Designing Data-Intensive Applications", 4590),
            "ELEC-001", product("ELEC-001", "Clavier mécanique", 8990));

    volatile Duration latency = Duration.ZERO;
    volatile boolean unavailable = false;

    void reset() {
        latency = Duration.ZERO;
        unavailable = false;
    }

    @Override
    public void getProduct(GetProductRequest request, StreamObserver<Product> responseObserver) {
        if (!latency.isZero()) {
            try {
                Thread.sleep(latency);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        if (unavailable) {
            responseObserver.onError(Status.UNAVAILABLE.withDescription("catalogue arrêté").asRuntimeException());
            return;
        }
        Product product = PRODUCTS.get(request.getSku());
        if (product == null) {
            responseObserver.onError(Status.NOT_FOUND.withDescription("Produit inconnu : " + request.getSku())
                    .asRuntimeException());
            return;
        }
        responseObserver.onNext(product);
        responseObserver.onCompleted();
    }

    private static Product product(String sku, String name, long cents) {
        return Product.newBuilder().setSku(sku).setName(name).setCategory(Category.CATEGORY_BOOK)
                .setPrice(Money.newBuilder().setCurrency("EUR").setAmountMinor(cents)).build();
    }
}
