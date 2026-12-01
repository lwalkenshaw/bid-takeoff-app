package com.bidtakeoff.gateway;

import org.springframework.cloud.gateway.route.RouteLocator;
import org.springframework.cloud.gateway.route.builder.RouteLocatorBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * One route per service. {@code lb://name} means "ask the registry where that service is and
 * balance across its instances", so no host or port is written down here.
 * The path is passed through unchanged: each service owns everything under its own prefix.
 */
@Configuration
class RouteConfig {

    @Bean
    RouteLocator routes(RouteLocatorBuilder builder) {
        return builder.routes()
                .route("ingestion", route -> route.path("/api/ingestion/**").uri("lb://ingestion-service"))
                .route("extraction", route -> route.path("/api/extraction/**").uri("lb://extraction-service"))
                .route("search", route -> route.path("/api/search/**").uri("lb://search-service"))
                .route("sync", route -> route.path("/api/sync/**").uri("lb://sync-service"))
                .route("webhooks", route -> route.path("/webhooks/**").uri("lb://sync-service"))
                .build();
    }
}
