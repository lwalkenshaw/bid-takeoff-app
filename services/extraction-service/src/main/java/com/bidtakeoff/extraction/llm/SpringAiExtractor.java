package com.bidtakeoff.extraction.llm;

import java.util.List;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.prompt.Prompt;

import com.bidtakeoff.messaging.DocumentIngestedPayload.Page;

import tools.jackson.databind.json.JsonMapper;

/**
 * Calls the model through Spring AI's ChatClient.
 *
 * The messages are passed as a ready-made Prompt, not through {@code .system(text)} and
 * {@code .user(text)}: those treat the text as a template, and both the JSON schema in the system
 * prompt and any brace in a bid document would be read as template variables.
 */
public class SpringAiExtractor implements TakeoffExtractor {

    private final ChatClient chat;
    private final String model;
    private final JsonMapper json;

    public SpringAiExtractor(ChatClient chat, String model, JsonMapper json) {
        this.chat = chat;
        this.model = model;
        this.json = json;
    }

    @Override
    public String name() {
        return "anthropic";
    }

    @Override
    public String model() {
        return model;
    }

    @Override
    public ExtractionResponse extract(String documentSha256, List<Page> pages) {
        Prompt prompt = new Prompt(List.of(
                new SystemMessage(TakeoffPrompt.system()),
                new UserMessage(TakeoffPrompt.userMessage(pages))));
        return ModelJson.parse(chat.prompt(prompt).call().content(), json);
    }
}
