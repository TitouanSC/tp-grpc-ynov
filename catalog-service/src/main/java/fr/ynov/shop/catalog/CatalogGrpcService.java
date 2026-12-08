package fr.ynov.shop.catalog;

import fr.ynov.shop.catalog.v1.CatalogServiceGrpc;
import fr.ynov.shop.catalog.v1.Category;
import fr.ynov.shop.catalog.v1.GetProductRequest;
import fr.ynov.shop.catalog.v1.ListProductsRequest;
import fr.ynov.shop.catalog.v1.Product;
import io.grpc.Status;
import io.grpc.stub.StreamObserver;
import org.springframework.stereotype.Service;

@Service
public class CatalogGrpcService extends CatalogServiceGrpc.CatalogServiceImplBase {

    private final ProductRepository repository;

    public CatalogGrpcService(ProductRepository repository) {
        this.repository = repository;
    }

    /** Unary. */
    @Override
    public void getProduct(GetProductRequest request, StreamObserver<Product> responseObserver) {
        String sku = request.getSku().trim();
        if (sku.isEmpty()) {
            responseObserver.onError(Status.INVALID_ARGUMENT
                    .withDescription("La référence (sku) est obligatoire")
                    .asRuntimeException());
            return;
        }
        repository.findBySku(sku).ifPresentOrElse(
                product -> {
                    responseObserver.onNext(product);
                    responseObserver.onCompleted();
                },
                () -> responseObserver.onError(Status.NOT_FOUND
                        .withDescription("Produit inconnu : " + sku)
                        .asRuntimeException()));
    }

    /** Server streaming : un message par produit. */
    @Override
    public void listProducts(ListProductsRequest request, StreamObserver<Product> responseObserver) {
        Category filter = request.getCategory();
        repository.findAll().stream()
                .filter(p -> filter == Category.CATEGORY_UNSPECIFIED || p.getCategory() == filter)
                .forEach(responseObserver::onNext);
        responseObserver.onCompleted();
    }
}
