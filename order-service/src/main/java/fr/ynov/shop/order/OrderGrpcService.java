package fr.ynov.shop.order;

import fr.ynov.shop.order.v1.CreateOrderRequest;
import fr.ynov.shop.order.v1.GetOrderRequest;
import fr.ynov.shop.order.v1.Order;
import fr.ynov.shop.order.v1.OrderError;
import fr.ynov.shop.order.v1.OrderServiceGrpc;
import fr.ynov.shop.order.v1.PlaceOrderResult;
import io.grpc.Status;
import io.grpc.stub.StreamObserver;
import org.springframework.stereotype.Service;

@Service
public class OrderGrpcService extends OrderServiceGrpc.OrderServiceImplBase {

    private final OrderProcessor processor;

    public OrderGrpcService(OrderProcessor processor) {
        this.processor = processor;
    }

    /** Unary. */
    @Override
    public void createOrder(CreateOrderRequest request, StreamObserver<Order> responseObserver) {
        try {
            responseObserver.onNext(processor.create(request));
            responseObserver.onCompleted();
        } catch (OrderException e) {
            responseObserver.onError(e.toStatusException());
        } catch (RuntimeException e) {
            responseObserver.onError(OrderProcessor.internal(e).toStatusException());
        }
    }

    /** Unary. */
    @Override
    public void getOrder(GetOrderRequest request, StreamObserver<Order> responseObserver) {
        processor.find(request.getOrderId()).ifPresentOrElse(
                order -> {
                    responseObserver.onNext(order);
                    responseObserver.onCompleted();
                },
                () -> responseObserver.onError(new OrderException(Status.Code.NOT_FOUND,
                        "Commande inconnue : " + request.getOrderId(), OrderException.SELF).toStatusException()));
    }

    /**
     * Bidirectional streaming : chaque commande recue produit immediatement un resultat.
     * Une commande en echec donne un resultat "error" mais le flux continue.
     */
    @Override
    public StreamObserver<CreateOrderRequest> placeOrders(StreamObserver<PlaceOrderResult> responseObserver) {
        return new StreamObserver<>() {
            private int index = 0;

            @Override
            public void onNext(CreateOrderRequest request) {
                PlaceOrderResult.Builder result = PlaceOrderResult.newBuilder().setIndex(index++);
                try {
                    result.setOrder(processor.create(request));
                } catch (OrderException e) {
                    result.setError(toError(e));
                } catch (RuntimeException e) {
                    result.setError(toError(OrderProcessor.internal(e)));
                }
                responseObserver.onNext(result.build());
            }

            @Override
            public void onError(Throwable t) {
                // Le client a annule le flux : plus rien a envoyer.
            }

            @Override
            public void onCompleted() {
                responseObserver.onCompleted();
            }
        };
    }

    private static OrderError toError(OrderException e) {
        return OrderError.newBuilder()
                .setCode(e.code().name())
                .setMessage(e.getMessage())
                .setSource(e.source())
                .build();
    }
}
