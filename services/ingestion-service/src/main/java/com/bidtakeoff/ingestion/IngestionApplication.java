package com.bidtakeoff.ingestion;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.annotation.EnableScheduling;

/** Scans com.bidtakeoff so the shared security configuration in the common module is picked up. */
@SpringBootApplication(scanBasePackages = "com.bidtakeoff")
@EnableConfigurationProperties(IngestionProperties.class)
@EnableAsync
@EnableScheduling
public class IngestionApplication {

    public static void main(String[] args) {
        SpringApplication.run(IngestionApplication.class, args);
    }
}
