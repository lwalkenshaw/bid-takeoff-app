package com.bidtakeoff.search.answer;

import java.util.List;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.prompt.Prompt;

import com.bidtakeoff.search.query.SearchViews.Hit;

import tools.jackson.databind.json.JsonMapper;

/**
 * Calls the model through Spring AI's ChatClient. The messages are passed as a ready-made Prompt,
 * so braces in the prompt or in a bid document are never read as template variables.
 */
public class SpringAiAnswerModel implements AnswerModel {

    private final ChatClient chat;
    private final String model;
    private final JsonMapper json;

    public SpringAiAnswerModel(ChatClient chat, String model, JsonMapper json) {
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
    public AnswerResponse answer(String question, List<String> scope, List<Hit> hits) {
        Prompt prompt = new Prompt(List.of(
                new SystemMessage(AnswerPrompt.system()),
                new UserMessage(AnswerPrompt.userMessage(question, hits))));
        return AnswerJson.parse(chat.prompt(prompt).call().content(), json);
    }
}
