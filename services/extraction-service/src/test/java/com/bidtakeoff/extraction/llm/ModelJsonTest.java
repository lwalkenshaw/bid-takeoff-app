package com.bidtakeoff.extraction.llm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.bidtakeoff.extraction.support.SamplePages;

import tools.jackson.databind.json.JsonMapper;

class ModelJsonTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Test
    void readsABareJsonObject() {
        ExtractionResponse response = ModelJson.parse("{\"items\":[{\"itemRef\":\"R-1\"}],\"notes\":[\"reference only\"]}", JSON);

        assertThat(response.items()).hasSize(1);
        assertThat(response.notes()).containsExactly("reference only");
    }

    @Test
    void stripsCodeFencesAndStrayProseAroundTheObject() {
        assertThat(ModelJson.parse("```json\n{\"items\":[],\"notes\":[]}\n```", JSON).items()).isEmpty();
        assertThat(ModelJson.parse("Here you go: {\"items\":[],\"notes\":[]}", JSON).items()).isEmpty();
    }

    @Test
    void failsLoudlyOnAReplyWithNoJsonOrNoItems() {
        assertThatThrownBy(() -> ModelJson.parse("I could not read this document.", JSON)).hasMessageContaining("No JSON object");
        assertThatThrownBy(() -> ModelJson.parse("{\"notes\":[]}", JSON)).hasMessageContaining("no \"items\" list");
        assertThatThrownBy(() -> ModelJson.parse("{\"items\": [}", JSON)).hasMessageContaining("not valid JSON");
    }

    @Test
    void thePromptCarriesTheRulesTheSchemaAndEachPageWithHowItWasRead() {
        String system = TakeoffPrompt.system();
        assertThat(system).contains("Never calculate, estimate").contains("ONLY a JSON object").contains("\"modelConfidence\"");

        String user = TakeoffPrompt.userMessage(SamplePages.pages(SamplePages.SCAN_SHA));
        assertThat(user).startsWith("Extract the takeoff line items").contains("<page number=\"1\" source=\"ocr\" ocr_confidence=\"75.0\">");
        assertThat(TakeoffPrompt.userMessage(List.copyOf(SamplePages.pages(SamplePages.ROOF_SHA)))).contains("<page number=\"3\" source=\"text\">");
    }
}
