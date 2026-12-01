package com.bidtakeoff;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.scheduling.annotation.EnableScheduling;

import com.bidtakeoff.sync.SyncProperties;

/**
 * Lives in com.bidtakeoff, the root package, so that components, entities and repositories in the
 * shared libraries are found as well as this service's own.
 */
@SpringBootApplication
@EnableConfigurationProperties(SyncProperties.class)
@EnableScheduling
public class SyncApplication {

    public static void main(String[] args) {
        SpringApplication.run(SyncApplication.class, args);
    }
}
