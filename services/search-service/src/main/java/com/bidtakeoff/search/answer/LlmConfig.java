package com.bidtakeoff.search.answer;

import org.springframework.ai.anthropic.AnthropicChatModel;
import org.springframework.ai.anthropic.AnthropicChatOptions;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.ResourceLoader;

import tools.jackson.databind.json.JsonMapper;

/**
 * Picks the answer model from app.llm.mode. The chat client is built by hand, and only when a
 * mode needs it, so the default (replay) starts with no API key.
 */
@Configuration
@EnableConfigurationProperties(LlmProperties.class)
class LlmConfig {

    @Bean
    AnswerModel answerModel(LlmProperties properties, ResourceLoader resources, JsonMapper json) {
        return switch (properties.mode()) {
            case "live" -> live(properties, json);
            case "record" -> recorded(RecordedAnswerModel.Mode.RECORD, properties, resources, live(properties, json), json);
            case "replay" -> recorded(RecordedAnswerModel.Mode.REPLAY, properties, resources, null, json);
            default -> throw new IllegalStateException(
                    "LLM_MODE must be replay, record or live, got \"" + properties.mode() + "\"");
        };
    }

    private static RecordedAnswerModel recorded(RecordedAnswerModel.Mode mode, LlmProperties properties, ResourceLoader resources,
            AnswerModel live, JsonMapper json) {
        return new RecordedAnswerModel(mode, resources, properties.fixturesLocation(), properties.recordDir(),
                properties.model(), live, json);
    }

    private static SpringAiAnswerModel live(LlmProperties properties, JsonMapper json) {
        if (properties.apiKey() == null || properties.apiKey().isBlank()) {
            throw new IllegalStateException("LLM_MODE=" + properties.mode()
                    + " needs ANTHROPIC_API_KEY. Use LLM_MODE=replay to run on recorded answers.");
        }
        AnthropicChatOptions options = AnthropicChatOptions.builder()
                .model(properties.model())
                .maxTokens(properties.maxTokens())
                .apiKey(properties.apiKey())
                .build();
        AnthropicChatModel chatModel = AnthropicChatModel.builder().options(options).build();
        return new SpringAiAnswerModel(ChatClient.create(chatModel), properties.model(), json);
    }
}
