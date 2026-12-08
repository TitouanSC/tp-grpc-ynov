package fr.ynov.shop.inventory;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.grpc.server.GlobalServerInterceptor;

@Configuration(proxyBeanMethods = false)
public class GrpcConfig {

    @Bean
    @GlobalServerInterceptor
    GrpcLoggingInterceptor grpcLoggingInterceptor() {
        return new GrpcLoggingInterceptor();
    }
}
