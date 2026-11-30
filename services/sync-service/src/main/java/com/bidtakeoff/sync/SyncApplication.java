package com.bidtakeoff.sync;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/** Scans com.bidtakeoff so the shared security configuration in the common module is picked up. */
@SpringBootApplication(scanBasePackages = "com.bidtakeoff")
public class SyncApplication {

    public static void main(String[] args) {
        SpringApplication.run(SyncApplication.class, args);
    }
}
