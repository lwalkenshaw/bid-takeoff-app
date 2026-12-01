package com.bidtakeoff.search.answer;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import tools.jackson.databind.json.JsonMapper;

/** Reads and checks the JSON object in a model's reply. A reply that breaks the shape fails loudly. */
public final class AnswerJson {

    private AnswerJson() {
    }

    public static AnswerResponse parse(String text, JsonMapper json) {
        String cleaned = text == null ? "" : text.strip();
        int start = cleaned.indexOf('{');
        int end = cleaned.lastIndexOf('}');
        if (start < 0 || end <= start) {
            throw new IllegalStateException("No JSON object in the model's reply: " + abbreviate(cleaned));
        }
        Map<?, ?> object;
        try {
            object = json.readValue(cleaned.substring(start, end + 1), Map.class);
        } catch (RuntimeException e) {
            throw new IllegalStateException("The model's reply is not valid JSON: " + e.getMessage(), e);
        }
        return fromMap(object);
    }

    static AnswerResponse fromMap(Map<?, ?> object) {
        if (!(object.get("answered") instanceof Boolean answered)) {
            throw new IllegalStateException("answered: expected true or false");
        }
        String answer = object.get("answer") instanceof String s ? s : "";
        if (answer.length() > 600) {
            throw new IllegalStateException("answer: expected at most 600 characters");
        }
        List<AnswerResponse.Citation> citations = new ArrayList<>();
        if (object.get("citations") instanceof List<?> raw) {
            if (raw.size() > 5) {
                throw new IllegalStateException("citations: expected at most 5");
            }
            for (Object entry : raw) {
                if (!(entry instanceof Map<?, ?> citation) || !(citation.get("passage") instanceof Number passage)
                        || passage.intValue() < 1 || !(citation.get("quote") instanceof String quote)
                        || quote.length() < 3 || quote.length() > 400) {
                    throw new IllegalStateException("citations: each needs a passage number and a quote of 3 to 400 characters");
                }
                citations.add(new AnswerResponse.Citation(passage.intValue(), quote));
            }
        }
        return new AnswerResponse(answered, answer, citations);
    }

    private static String abbreviate(String text) {
        return text.length() > 200 ? text.substring(0, 200) + "…" : text;
    }
}
