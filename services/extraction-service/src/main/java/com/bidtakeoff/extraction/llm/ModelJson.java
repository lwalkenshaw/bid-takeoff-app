package com.bidtakeoff.extraction.llm;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import tools.jackson.databind.json.JsonMapper;

/** Reads the JSON object out of a model's text reply. */
public final class ModelJson {

    private ModelJson() {
    }

    /**
     * Tolerates a stray code fence or a sentence around the object, and nothing else: a reply that
     * does not contain an object with an "items" list fails loudly. Nothing is patched up.
     */
    public static ExtractionResponse parse(String text, JsonMapper json) {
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
        if (!(object.get("items") instanceof List<?> items)) {
            throw new IllegalStateException("The model's reply has no \"items\" list: " + abbreviate(cleaned));
        }
        List<String> notes = new ArrayList<>();
        if (object.get("notes") instanceof List<?> rawNotes) {
            rawNotes.stream().filter(String.class::isInstance).map(String.class::cast).forEach(notes::add);
        }
        return new ExtractionResponse(new ArrayList<>(items), notes);
    }

    private static String abbreviate(String text) {
        return text.length() > 200 ? text.substring(0, 200) + "…" : text;
    }
}
