package com.bidtakeoff.extraction.llm;

import org.springframework.ai.anthropic.AnthropicChatModel;
import org.springframework.ai.anthropic.AnthropicChatOptions;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.ResourceLoader;

import tools.jackson.databind.json.JsonMapper;

/**
 * Picks the extractor from app.llm.mode. The model client is built here, by hand, and only when a
 * mode needs it: with Spring AI's auto-configuration the service would need an API key just to
 * start, and the default (replay) must run with none.
 */
@Configuration
@EnableConfigurationProperties(LlmProperties.class)
class LlmConfig {

    @Bean
    TakeoffExtractor takeoffExtractor(LlmProperties properties, ResourceLoader resources, JsonMapper json) {
        return switch (properties.mode()) {
            case "live" -> live(properties, json);
            case "record" -> recorded(RecordedExtractor.Mode.RECORD, properties, resources, live(properties, json), json);
            case "replay" -> recorded(RecordedExtractor.Mode.REPLAY, properties, resources, null, json);
            default -> throw new IllegalStateException(
                    "LLM_MODE must be replay, record or live, got \"" + properties.mode() + "\"");
        };
    }

    private static RecordedExtractor recorded(RecordedExtractor.Mode mode, LlmProperties properties, ResourceLoader resources,
            TakeoffExtractor live, JsonMapper json) {
        return new RecordedExtractor(mode, resources, properties.fixturesLocation(), properties.recordDir(),
                properties.model(), live, json);
    }

    private static SpringAiExtractor live(LlmProperties properties, JsonMapper json) {
        if (properties.apiKey() == null || properties.apiKey().isBlank()) {
            throw new IllegalStateException("LLM_MODE=" + properties.mode()
                    + " needs ANTHROPIC_API_KEY. Use LLM_MODE=replay to run on recorded responses.");
        }
        AnthropicChatOptions options = AnthropicChatOptions.builder()
                .model(properties.model())
                // Thinking shares this budget on current models, so leave room beyond the JSON itself.
                .maxTokens(properties.maxTokens())
                .apiKey(properties.apiKey())
                .build();
        AnthropicChatModel chatModel = AnthropicChatModel.builder().options(options).build();
        return new SpringAiExtractor(ChatClient.create(chatModel), properties.model(), json);
    }
}
