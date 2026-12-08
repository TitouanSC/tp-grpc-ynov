package fr.ynov.shop.catalog;

import io.grpc.Metadata;
import io.grpc.ServerCall;
import io.grpc.ServerCallHandler;
import io.grpc.ServerInterceptor;
import java.time.Duration;

/**
 * Ralentit artificiellement les appels metier (scenario 11 de la recette).
 * Active avec : --catalog.simulated-latency=3s
 */
public class SimulatedLatencyInterceptor implements ServerInterceptor {

    private final Duration latency;

    public SimulatedLatencyInterceptor(Duration latency) {
        this.latency = latency;
    }

    @Override
    public <Q, R> ServerCall.Listener<Q> interceptCall(ServerCall<Q, R> call, Metadata headers,
                                                       ServerCallHandler<Q, R> next) {
        boolean businessCall = call.getMethodDescriptor().getFullMethodName().startsWith("shop.");
        if (businessCall && !latency.isZero()) {
            try {
                Thread.sleep(latency);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        return next.startCall(call, headers);
    }
}
