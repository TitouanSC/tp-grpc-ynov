package fr.ynov.shop.inventory;

import fr.ynov.shop.common.v1.SkuQuantity;
import fr.ynov.shop.inventory.v1.GetStockRequest;
import fr.ynov.shop.inventory.v1.InventoryServiceGrpc;
import fr.ynov.shop.inventory.v1.ReserveRequest;
import fr.ynov.shop.inventory.v1.ReserveResponse;
import fr.ynov.shop.inventory.v1.RestockSummary;
import fr.ynov.shop.inventory.v1.StockLevel;
import io.grpc.Status;
import io.grpc.stub.StreamObserver;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Service;

@Service
public class InventoryGrpcService extends InventoryServiceGrpc.InventoryServiceImplBase {

    private final StockStore store;

    public InventoryGrpcService(StockStore store) {
        this.store = store;
    }

    /** Unary : 0 pour une reference inconnue. */
    @Override
    public void getStock(GetStockRequest request, StreamObserver<StockLevel> responseObserver) {
        responseObserver.onNext(StockLevel.newBuilder()
                .setSku(request.getSku())
                .setQuantity(store.quantity(request.getSku()))
                .build());
        responseObserver.onCompleted();
    }

    /** Unary : tout ou rien. */
    @Override
    public void reserve(ReserveRequest request, StreamObserver<ReserveResponse> responseObserver) {
        try {
            responseObserver.onNext(ReserveResponse.newBuilder()
                    .addAllReservations(store.reserve(request.getItemsList()))
                    .build());
            responseObserver.onCompleted();
        } catch (StockException e) {
            responseObserver.onError(e.toStatus().asRuntimeException());
        }
    }

    /** Client streaming : on accumule les lignes, on applique et on repond a la fin du flux. */
    @Override
    public StreamObserver<SkuQuantity> restock(StreamObserver<RestockSummary> responseObserver) {
        return new StreamObserver<>() {
            private final List<SkuQuantity> lines = new ArrayList<>();

            @Override
            public void onNext(SkuQuantity line) {
                lines.add(line);
            }

            @Override
            public void onError(Throwable t) {
                // Le client a abandonne : rien n'a ete applique, rien a faire.
            }

            @Override
            public void onCompleted() {
                try {
                    responseObserver.onNext(store.restock(lines));
                    responseObserver.onCompleted();
                } catch (StockException e) {
                    responseObserver.onError(e.toStatus().asRuntimeException());
                } catch (RuntimeException e) {
                    responseObserver.onError(Status.INTERNAL.withDescription(e.getMessage()).asRuntimeException());
                }
            }
        };
    }
}
