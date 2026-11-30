package com.bidtakeoff.discovery;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

@SpringBootTest
class DiscoveryApplicationTest {

    @Test
    void startsARegistry() {
        // The context loading is the test: the Eureka server auto-configuration must wire up.
    }
}
