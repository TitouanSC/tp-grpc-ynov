package fr.ynov.shop.order;

import fr.ynov.shop.common.v1.SkuQuantity;
import fr.ynov.shop.inventory.v1.InventoryServiceGrpc;
import fr.ynov.shop.inventory.v1.Reservation;
import fr.ynov.shop.inventory.v1.ReserveRequest;
import fr.ynov.shop.inventory.v1.ReserveResponse;
import io.grpc.Status;
import io.grpc.stub.StreamObserver;
import java.util.HashMap;
import java.util.Map;

/** Double du stock : reservation "tout ou rien", comme le vrai service. */
class FakeInventory extends InventoryServiceGrpc.InventoryServiceImplBase {

    private final Map<String, Integer> stock = new HashMap<>();
    private int sequence;

    synchronized void reset() {
        stock.clear();
        stock.put("BOOK-001", 10);
        stock.put("BOOK-002", 3);
        stock.put("ELEC-001", 5);
        sequence = 0;
    }

    synchronized int stockOf(String sku) {
        return stock.getOrDefault(sku, 0);
    }

    @Override
    public synchronized void reserve(ReserveRequest request, StreamObserver<ReserveResponse> responseObserver) {
        for (SkuQuantity item : request.getItemsList()) {
            if (stockOf(item.getSku()) < item.getQuantity()) {
                responseObserver.onError(Status.FAILED_PRECONDITION
                        .withDescription("Stock insuffisant pour " + item.getSku()).asRuntimeException());
                return;
            }
        }
        ReserveResponse.Builder response = ReserveResponse.newBuilder();
        for (SkuQuantity item : request.getItemsList()) {
            int remaining = stock.merge(item.getSku(), -item.getQuantity(), Integer::sum);
            response.addReservations(Reservation.newBuilder().setReservationId("RES-" + (++sequence))
                    .setSku(item.getSku()).setQuantity(item.getQuantity()).setRemainingQuantity(remaining));
        }
        responseObserver.onNext(response.build());
        responseObserver.onCompleted();
    }
}
