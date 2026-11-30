package com.bidtakeoff.ingestion;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/** Scans com.bidtakeoff so the shared security configuration in the common module is picked up. */
@SpringBootApplication(scanBasePackages = "com.bidtakeoff")
public class IngestionApplication {

    public static void main(String[] args) {
        SpringApplication.run(IngestionApplication.class, args);
    }
}
