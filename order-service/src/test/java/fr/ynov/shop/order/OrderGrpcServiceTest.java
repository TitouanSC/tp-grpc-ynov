package fr.ynov.shop.order;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import fr.ynov.shop.common.v1.SkuQuantity;
import fr.ynov.shop.order.v1.CreateOrderRequest;
import fr.ynov.shop.order.v1.GetOrderRequest;
import fr.ynov.shop.order.v1.Order;
import fr.ynov.shop.order.v1.OrderLine;
import fr.ynov.shop.order.v1.OrderServiceGrpc;
import fr.ynov.shop.order.v1.OrderStatus;
import fr.ynov.shop.order.v1.PlaceOrderResult;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import io.grpc.stub.StreamObserver;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.grpc.test.autoconfigure.AutoConfigureTestGrpcTransport;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.grpc.client.GrpcChannelFactory;

/**
 * Le catalogue et le stock sont remplaces par des doubles exposes dans le meme serveur
 * in-process : aucun autre service n'est demarre et aucun port n'est ouvert.
 */
@SpringBootTest(properties = "shop.downstream.deadline=500ms")
@AutoConfigureTestGrpcTransport
class OrderGrpcServiceTest {

    @TestConfiguration
    static class Fakes {
        @Bean
        FakeCatalog fakeCatalog() {
            return new FakeCatalog();
        }

        @Bean
        FakeInventory fakeInventory() {
            return new FakeInventory();
        }
    }

    @Autowired
    GrpcChannelFactory channels;
    @Autowired
    FakeCatalog catalog;
    @Autowired
    FakeInventory inventory;

    OrderServiceGrpc.OrderServiceBlockingStub orders;
    OrderServiceGrpc.OrderServiceStub asyncOrders;

    @BeforeEach
    void setUp() {
        catalog.reset();
        inventory.reset();
        var channel = channels.createChannel("order");
        orders = OrderServiceGrpc.newBlockingStub(channel);
        asyncOrders = OrderServiceGrpc.newStub(channel);
    }

    @Test
    void createOrder_computesAmountsAndReservesStock() {
        Order order = orders.createOrder(order(line("BOOK-001", 2), line("ELEC-001", 1)));

        assertThat(order.getOrderId()).isNotBlank();
        assertThat(order.getStatus()).isEqualTo(OrderStatus.ORDER_STATUS_CONFIRMED);
        assertThat(order.hasCreatedAt()).isTrue();
        assertThat(order.getTotal().getAmountMinor()).isEqualTo(15570); // 155,70 EUR
        assertThat(order.getTotal().getCurrency()).isEqualTo("EUR");
        OrderLine first = order.getLines(0);
        assertThat(first.getProductName()).isEqualTo("Clean Architecture");
        assertThat(first.getUnitPrice().getAmountMinor()).isEqualTo(3290);
        assertThat(first.getLineTotal().getAmountMinor()).isEqualTo(6580);
        assertThat(order.getLinesList()).allSatisfy(l -> assertThat(l.getReservationId()).isNotBlank());
        assertThat(inventory.stockOf("BOOK-001")).isEqualTo(8);
    }

    @Test
    void getOrder_returnsTheSameOrder() {
        Order created = orders.createOrder(order(line("BOOK-001", 1)));

        Order read = orders.getOrder(GetOrderRequest.newBuilder().setOrderId(created.getOrderId()).build());

        assertThat(read).isEqualTo(created);
    }

    @Test
    void getOrder_unknown_isNotFound() {
        assertError(() -> orders.getOrder(GetOrderRequest.newBuilder().setOrderId("ORD-404").build()),
                Status.Code.NOT_FOUND, "order-service");
    }

    @Test
    void createOrder_unknownProduct_isNotFoundFromCatalog() {
        assertError(() -> orders.createOrder(order(line("NOPE-001", 1))), Status.Code.NOT_FOUND, "catalog-service");
    }

    @Test
    void createOrder_oneLineCannotBeServed_nothingIsReserved() {
        assertError(() -> orders.createOrder(order(line("BOOK-001", 1), line("BOOK-002", 5))),
                Status.Code.FAILED_PRECONDITION, "inventory-service");

        assertThat(inventory.stockOf("BOOK-001")).isEqualTo(10);
        assertThat(inventory.stockOf("BOOK-002")).isEqualTo(3);
    }

    @Test
    void createOrder_invalidRequests_areInvalidArgument() {
        assertError(() -> orders.createOrder(order()), Status.Code.INVALID_ARGUMENT, "order-service");
        assertError(() -> orders.createOrder(order(line("BOOK-001", 0))), Status.Code.INVALID_ARGUMENT, "order-service");
        assertError(() -> orders.createOrder(CreateOrderRequest.newBuilder().addLines(line("BOOK-001", 1)).build()),
                Status.Code.INVALID_ARGUMENT, "order-service");
    }

    @Test
    void createOrder_catalogUnavailable_isUnavailable() {
        catalog.unavailable = true;

        assertError(() -> orders.createOrder(order(line("BOOK-001", 1))), Status.Code.UNAVAILABLE, "catalog-service");
        assertThat(inventory.stockOf("BOOK-001")).isEqualTo(10);
    }

    @Test
    void createOrder_slowCatalog_isDeadlineExceededAfterConfiguredDelay() {
        catalog.latency = Duration.ofSeconds(3);

        long start = System.nanoTime();
        assertError(() -> orders.createOrder(order(line("BOOK-001", 1))),
                Status.Code.DEADLINE_EXCEEDED, "catalog-service");
        Duration elapsed = Duration.ofNanos(System.nanoTime() - start);

        assertThat(elapsed).isBetween(Duration.ofMillis(400), Duration.ofMillis(1500));
        assertThat(inventory.stockOf("BOOK-001")).isEqualTo(10);
    }

    @Test
    void placeOrders_bidiStreaming_oneResultPerOrder_errorsDoNotStopTheStream() throws Exception {
        List<PlaceOrderResult> results = new CopyOnWriteArrayList<>();
        CompletableFuture<Void> done = new CompletableFuture<>();
        StreamObserver<CreateOrderRequest> requests = asyncOrders.placeOrders(new StreamObserver<>() {
            @Override public void onNext(PlaceOrderResult value) { results.add(value); }
            @Override public void onError(Throwable t) { done.completeExceptionally(t); }
            @Override public void onCompleted() { done.complete(null); }
        });

        requests.onNext(order(line("BOOK-001", 1)));
        requests.onNext(order(line("NOPE-001", 1)));
        requests.onNext(order(line("ELEC-001", 1)));
        requests.onCompleted();
        done.get(5, TimeUnit.SECONDS);

        assertThat(results).hasSize(3);
        assertThat(results).extracting(PlaceOrderResult::getIndex).containsExactly(0, 1, 2);
        assertThat(results.get(0).hasOrder()).isTrue();
        assertThat(results.get(1).getError().getCode()).isEqualTo("NOT_FOUND");
        assertThat(results.get(1).getError().getSource()).isEqualTo("catalog-service");
        assertThat(results.get(2).hasOrder()).isTrue();
    }

    private static void assertError(Runnable call, Status.Code code, String source) {
        assertThatThrownBy(call::run).isInstanceOfSatisfying(StatusRuntimeException.class, e -> {
            assertThat(e.getStatus().getCode()).isEqualTo(code);
            assertThat(e.getStatus().getDescription()).startsWith("[" + source + "]");
            assertThat(e.getTrailers().get(OrderException.ERROR_SOURCE)).isEqualTo(source);
        });
    }

    private static SkuQuantity line(String sku, int quantity) {
        return SkuQuantity.newBuilder().setSku(sku).setQuantity(quantity).build();
    }

    private static CreateOrderRequest order(SkuQuantity... lines) {
        return CreateOrderRequest.newBuilder().setCustomerId("CUST-1").addAllLines(List.of(lines)).build();
    }
}
