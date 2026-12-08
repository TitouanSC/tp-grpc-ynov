package fr.ynov.shop.catalog;

import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.grpc.server.GlobalServerInterceptor;

@Configuration(proxyBeanMethods = false)
public class GrpcConfig {

    /** Applique a tous les services exposes. Ordre le plus bas = le plus a l'exterieur. */
    @Bean
    @Order(0)
    @GlobalServerInterceptor
    GrpcLoggingInterceptor grpcLoggingInterceptor() {
        return new GrpcLoggingInterceptor();
    }

    @Bean
    @Order(10)
    @GlobalServerInterceptor
    SimulatedLatencyInterceptor simulatedLatencyInterceptor(
            @Value("${catalog.simulated-latency:0s}") Duration latency) {
        return new SimulatedLatencyInterceptor(latency);
    }
}
