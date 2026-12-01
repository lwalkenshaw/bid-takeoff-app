package com.bidtakeoff.gateway;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.reactive.server.SecurityMockServerConfigurers.springSecurity;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.cloud.gateway.route.Route;
import org.springframework.cloud.gateway.route.RouteLocator;
import org.springframework.context.ApplicationContext;
import org.springframework.test.web.reactive.server.WebTestClient;

@SpringBootTest(properties = "eureka.client.enabled=false")
class GatewaySecurityTest {

    @Autowired
    ApplicationContext context;

    @Autowired
    RouteLocator routes;

    WebTestClient client;

    @BeforeEach
    void setUp() {
        client = WebTestClient.bindToApplicationContext(context).apply(springSecurity()).configureClient().build();
    }

    @Test
    void rejectsARequestWithNoTokenBeforeItReachesAService() {
        client.get().uri("/api/ingestion/ping").exchange().expectStatus().isUnauthorized();
    }

    @Test
    void rejectsATokenItCannotVerify() {
        client.get().uri("/api/search/ping").header("Authorization", "Bearer not-a-real-token")
                .exchange().expectStatus().isUnauthorized();
    }

    @Test
    void healthIsOpenSoOrchestratorsCanProbeIt() {
        client.get().uri("/actuator/health").exchange()
                .expectStatus().value(status -> assertThat(status).isNotIn(401, 403));
    }

    @Test
    void hasOneRoutePerServiceResolvedThroughTheRegistry() {
        assertThat(routes.getRoutes().collectList().block())
                .extracting(Route::getId, route -> route.getUri().toString())
                .containsExactlyInAnyOrder(
                        org.assertj.core.groups.Tuple.tuple("ingestion", "lb://ingestion-service"),
                        org.assertj.core.groups.Tuple.tuple("extraction", "lb://extraction-service"),
                        org.assertj.core.groups.Tuple.tuple("search", "lb://search-service"),
                        org.assertj.core.groups.Tuple.tuple("sync", "lb://sync-service"),
                        org.assertj.core.groups.Tuple.tuple("webhooks", "lb://sync-service"));
    }

    @Test
    void everyResponseCarriesARequestIdEvenWhenTheRequestIsRejected() {
        client.get().uri("/api/ingestion/ping").exchange()
                .expectStatus().isUnauthorized()
                .expectHeader().value("X-Request-Id", id -> assertThat(id).matches("[0-9a-f-]{36}"));
    }

    @Test
    void aCallersOwnRequestIdIsKeptIfItIsSafeToLogAndReplacedIfNot() {
        client.get().uri("/api/ingestion/ping").header("X-Request-Id", "bug-report-4711").exchange()
                .expectHeader().valueEquals("X-Request-Id", "bug-report-4711");
        client.get().uri("/api/ingestion/ping").header("X-Request-Id", "two words; DROP").exchange()
                .expectHeader().value("X-Request-Id", id -> assertThat(id).matches("[0-9a-f-]{36}"));
    }

    @Test
    void webhooksPassWithoutATokenBecauseTheirSignatureIsCheckedByTheService() {
        // No registry in this test, so the route cannot be resolved; what matters is that security let it through.
        client.post().uri("/webhooks/accounting").exchange()
                .expectStatus().value(status -> assertThat(status).isNotIn(401, 403));
    }
}
