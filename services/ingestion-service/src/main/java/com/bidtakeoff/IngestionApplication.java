package com.bidtakeoff;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.annotation.EnableScheduling;

import com.bidtakeoff.ingestion.IngestionProperties;

/**
 * Lives in com.bidtakeoff, the root package, so that components, entities and repositories in the
 * shared libraries are found as well as this service's own.
 */
@SpringBootApplication
@EnableConfigurationProperties(IngestionProperties.class)
@EnableAsync
@EnableScheduling
public class IngestionApplication {

    public static void main(String[] args) {
        SpringApplication.run(IngestionApplication.class, args);
    }
}
