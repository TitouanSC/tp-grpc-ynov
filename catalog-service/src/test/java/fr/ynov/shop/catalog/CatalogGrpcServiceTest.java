package fr.ynov.shop.catalog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import fr.ynov.shop.catalog.v1.CatalogServiceGrpc;
import fr.ynov.shop.catalog.v1.Category;
import fr.ynov.shop.catalog.v1.GetProductRequest;
import fr.ynov.shop.catalog.v1.ListProductsRequest;
import fr.ynov.shop.catalog.v1.Product;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.grpc.test.autoconfigure.AutoConfigureTestGrpcTransport;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.grpc.client.GrpcChannelFactory;

/** Serveur et client en memoire (in-process) : aucun port reseau n'est ouvert. */
@SpringBootTest
@AutoConfigureTestGrpcTransport
class CatalogGrpcServiceTest {

    @Autowired
    GrpcChannelFactory channels;

    CatalogServiceGrpc.CatalogServiceBlockingStub catalog;

    @BeforeEach
    void setUp() {
        catalog = CatalogServiceGrpc.newBlockingStub(channels.createChannel("catalog"));
    }

    @Test
    void getProduct_returnsKnownProduct() {
        Product product = catalog.getProduct(GetProductRequest.newBuilder().setSku("BOOK-001").build());

        assertThat(product.getName()).isEqualTo("Clean Architecture");
        assertThat(product.getCategory()).isEqualTo(Category.CATEGORY_BOOK);
        assertThat(product.getPrice().getAmountMinor()).isEqualTo(3290);
        assertThat(product.getPrice().getCurrency()).isEqualTo("EUR");
    }

    @Test
    void getProduct_unknownSku_isNotFound() {
        assertThatThrownBy(() -> catalog.getProduct(GetProductRequest.newBuilder().setSku("NOPE-404").build()))
                .isInstanceOfSatisfying(StatusRuntimeException.class,
                        e -> assertThat(e.getStatus().getCode()).isEqualTo(Status.Code.NOT_FOUND));
    }

    @Test
    void getProduct_blankSku_isInvalidArgument() {
        assertThatThrownBy(() -> catalog.getProduct(GetProductRequest.newBuilder().setSku("  ").build()))
                .isInstanceOfSatisfying(StatusRuntimeException.class,
                        e -> assertThat(e.getStatus().getCode()).isEqualTo(Status.Code.INVALID_ARGUMENT));
    }

    @Test
    void listProducts_withoutFilter_streamsAllProducts() {
        List<Product> products = list(Category.CATEGORY_UNSPECIFIED);

        assertThat(products).extracting(Product::getSku)
                .containsExactly("BOOK-001", "BOOK-002", "ELEC-001", "ELEC-002", "CLOT-001");
    }

    @Test
    void listProducts_filteredByCategory() {
        assertThat(list(Category.CATEGORY_BOOK)).extracting(Product::getSku)
                .containsExactly("BOOK-001", "BOOK-002");
        assertThat(list(Category.CATEGORY_CLOTHING)).extracting(Product::getSku)
                .containsExactly("CLOT-001");
    }

    private List<Product> list(Category category) {
        List<Product> result = new ArrayList<>();
        catalog.listProducts(ListProductsRequest.newBuilder().setCategory(category).build())
                .forEachRemaining(result::add);
        return result;
    }
}
