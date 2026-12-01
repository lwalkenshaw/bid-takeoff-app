package com.bidtakeoff.extraction;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("app.review")
public record ReviewProperties(double ocrLowConfidence, double modelLowConfidence) {
}
