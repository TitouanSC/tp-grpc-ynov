package fr.ynov.shop.order;

import fr.ynov.shop.catalog.v1.CatalogServiceGrpc;
import fr.ynov.shop.inventory.v1.InventoryServiceGrpc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.grpc.client.GrpcChannelFactory;
import org.springframework.grpc.server.GlobalServerInterceptor;

@Configuration(proxyBeanMethods = false)
public class GrpcConfig {

    @Bean
    @GlobalServerInterceptor
    GrpcLoggingInterceptor grpcLoggingInterceptor() {
        return new GrpcLoggingInterceptor();
    }

    /** "catalog" = nom du canal, dont l'adresse est dans spring.grpc.client.channel.catalog.target */
    @Bean
    CatalogServiceGrpc.CatalogServiceBlockingStub catalogStub(GrpcChannelFactory channels) {
        return CatalogServiceGrpc.newBlockingStub(channels.createChannel("catalog"));
    }

    @Bean
    InventoryServiceGrpc.InventoryServiceBlockingStub inventoryStub(GrpcChannelFactory channels) {
        return InventoryServiceGrpc.newBlockingStub(channels.createChannel("inventory"));
    }
}
