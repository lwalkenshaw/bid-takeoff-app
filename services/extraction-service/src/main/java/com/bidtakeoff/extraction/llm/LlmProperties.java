package com.bidtakeoff.extraction.llm;

import java.nio.file.Path;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * @param mode             replay (recorded responses, no key needed), record (call the model and
 *                         save each new response) or live (call the model every time)
 * @param fixturesLocation where replay reads recorded responses from
 * @param recordDir        where record mode saves new ones
 */
@ConfigurationProperties("app.llm")
public record LlmProperties(String mode, String model, String apiKey, int maxTokens, String fixturesLocation, Path recordDir) {
}
