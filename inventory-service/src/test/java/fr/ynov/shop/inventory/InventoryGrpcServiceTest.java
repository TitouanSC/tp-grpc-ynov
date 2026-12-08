package fr.ynov.shop.inventory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import fr.ynov.shop.common.v1.SkuQuantity;
import fr.ynov.shop.inventory.v1.GetStockRequest;
import fr.ynov.shop.inventory.v1.InventoryServiceGrpc;
import fr.ynov.shop.inventory.v1.Reservation;
import fr.ynov.shop.inventory.v1.ReserveRequest;
import fr.ynov.shop.inventory.v1.ReserveResponse;
import fr.ynov.shop.inventory.v1.RestockSummary;
import fr.ynov.shop.inventory.v1.StockLevel;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import io.grpc.stub.StreamObserver;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.grpc.test.autoconfigure.AutoConfigureTestGrpcTransport;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.grpc.client.GrpcChannelFactory;

@SpringBootTest
@AutoConfigureTestGrpcTransport
class InventoryGrpcServiceTest {

    @Autowired
    GrpcChannelFactory channels;

    @Autowired
    StockStore store;

    InventoryServiceGrpc.InventoryServiceBlockingStub inventory;
    InventoryServiceGrpc.InventoryServiceStub asyncInventory;

    @BeforeEach
    void setUp() {
        store.reset();
        var channel = channels.createChannel("inventory");
        inventory = InventoryServiceGrpc.newBlockingStub(channel);
        asyncInventory = InventoryServiceGrpc.newStub(channel);
    }

    @Test
    void getStock_knownAndUnknownSku() {
        assertThat(stock("BOOK-002")).isEqualTo(3);
        assertThat(stock("UNKNOWN")).isZero();
    }

    @Test
    void reserve_decrementsStockAndReturnsReservation() {
        ReserveResponse response = inventory.reserve(request(line("BOOK-001", 2)));

        Reservation reservation = response.getReservations(0);
        assertThat(reservation.getReservationId()).isNotBlank();
        assertThat(reservation.getRemainingQuantity()).isEqualTo(8);
        assertThat(stock("BOOK-001")).isEqualTo(8);
    }

    @Test
    void reserve_insufficientStock_isFailedPrecondition_andNothingIsReserved() {
        assertThatThrownBy(() -> inventory.reserve(request(line("BOOK-001", 1), line("BOOK-002", 5))))
                .isInstanceOfSatisfying(StatusRuntimeException.class,
                        e -> assertThat(e.getStatus().getCode()).isEqualTo(Status.Code.FAILED_PRECONDITION));

        assertThat(stock("BOOK-001")).isEqualTo(10);
        assertThat(stock("BOOK-002")).isEqualTo(3);
    }

    @Test
    void reserve_sameSkuOnTwoLines_isCheckedAsAWhole() {
        assertThatThrownBy(() -> inventory.reserve(request(line("BOOK-002", 2), line("BOOK-002", 2))))
                .isInstanceOfSatisfying(StatusRuntimeException.class,
                        e -> assertThat(e.getStatus().getCode()).isEqualTo(Status.Code.FAILED_PRECONDITION));
        assertThat(stock("BOOK-002")).isEqualTo(3);
    }

    @Test
    void reserve_incoherentRequests_areInvalidArgument() {
        for (ReserveRequest bad : List.of(
                ReserveRequest.getDefaultInstance(),
                request(line("BOOK-001", 0)),
                request(line("BOOK-001", -3)),
                request(line("", 1)))) {
            assertThatThrownBy(() -> inventory.reserve(bad))
                    .isInstanceOfSatisfying(StatusRuntimeException.class,
                            e -> assertThat(e.getStatus().getCode()).isEqualTo(Status.Code.INVALID_ARGUMENT));
        }
        assertThat(stock("BOOK-001")).isEqualTo(10);
    }

    @Test
    void reserve_concurrentRequests_neverGoBelowZero() throws Exception {
        int clients = 50; // 50 clients veulent 1 x ELEC-001, il n'y en a que 5
        ExecutorService pool = Executors.newFixedThreadPool(16);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger ok = new AtomicInteger();
        AtomicInteger refused = new AtomicInteger();
        List<CompletableFuture<Void>> futures = new ArrayList<>();
        for (int i = 0; i < clients; i++) {
            futures.add(CompletableFuture.runAsync(() -> {
                try {
                    start.await();
                    inventory.reserve(request(line("ELEC-001", 1)));
                    ok.incrementAndGet();
                } catch (StatusRuntimeException e) {
                    assertThat(e.getStatus().getCode()).isEqualTo(Status.Code.FAILED_PRECONDITION);
                    refused.incrementAndGet();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }, pool));
        }
        start.countDown();
        CompletableFuture.allOf(futures.toArray(CompletableFuture[]::new)).get(30, TimeUnit.SECONDS);
        pool.shutdown();

        assertThat(ok.get()).isEqualTo(5);
        assertThat(refused.get()).isEqualTo(45);
        assertThat(stock("ELEC-001")).isZero();
    }

    @Test
    void restock_clientStreaming_returnsSummary() throws Exception {
        CompletableFuture<RestockSummary> result = new CompletableFuture<>();
        StreamObserver<SkuQuantity> requests = asyncInventory.restock(observer(result));
        requests.onNext(line("ELEC-002", 5));
        requests.onNext(line("ELEC-002", 3));
        requests.onNext(line("NEW-001", 7));
        requests.onCompleted();

        RestockSummary summary = result.get(5, TimeUnit.SECONDS);
        assertThat(summary.getLineCount()).isEqualTo(3);
        assertThat(summary.getTotalUnits()).isEqualTo(15);
        assertThat(summary.getFinalLevelsList()).extracting(StockLevel::getSku, StockLevel::getQuantity)
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple("ELEC-002", 8),
                        org.assertj.core.groups.Tuple.tuple("NEW-001", 7));
        assertThat(stock("NEW-001")).isEqualTo(7);
    }

    @Test
    void restock_invalidLine_isInvalidArgument_andNothingIsApplied() {
        CompletableFuture<RestockSummary> result = new CompletableFuture<>();
        StreamObserver<SkuQuantity> requests = asyncInventory.restock(observer(result));
        requests.onNext(line("ELEC-002", 5));
        requests.onNext(line("ELEC-002", -1));
        requests.onCompleted();

        assertThatThrownBy(() -> result.get(5, TimeUnit.SECONDS))
                .hasCauseInstanceOf(StatusRuntimeException.class)
                .cause()
                .satisfies(e -> assertThat(((StatusRuntimeException) e).getStatus().getCode())
                        .isEqualTo(Status.Code.INVALID_ARGUMENT));
        assertThat(stock("ELEC-002")).isZero();
    }

    private int stock(String sku) {
        return inventory.getStock(GetStockRequest.newBuilder().setSku(sku).build()).getQuantity();
    }

    private static SkuQuantity line(String sku, int quantity) {
        return SkuQuantity.newBuilder().setSku(sku).setQuantity(quantity).build();
    }

    private static ReserveRequest request(SkuQuantity... items) {
        return ReserveRequest.newBuilder().addAllItems(List.of(items)).build();
    }

    private static <T> StreamObserver<T> observer(CompletableFuture<T> future) {
        return new StreamObserver<>() {
            @Override public void onNext(T value) { future.complete(value); }
            @Override public void onError(Throwable t) { future.completeExceptionally(t); }
            @Override public void onCompleted() { }
        };
    }
}
