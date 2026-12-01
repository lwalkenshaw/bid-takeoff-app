package com.bidtakeoff.search.answer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.core.io.DefaultResourceLoader;

import com.bidtakeoff.search.query.SearchViews.Hit;

import tools.jackson.databind.json.JsonMapper;

class RecordedAnswerModelTest {

    private static final String MODEL = "claude-sonnet-5-5";
    private static final List<String> ROOF = List.of("48c79e3e2e269c1b");
    private static final JsonMapper JSON = JsonMapper.builder().build();

    @TempDir
    Path recordDir;

    private RecordedAnswerModel replay(String location) {
        return new RecordedAnswerModel(RecordedAnswerModel.Mode.REPLAY, new DefaultResourceLoader(), location, recordDir, MODEL, null, JSON);
    }

    @Test
    void theKeyIsTheQuestionTheDocumentsThePromptVersionAndTheModel() {
        assertThat(RecordedAnswerModel.fixtureKey("How long is the finish warranty?", ROOF, MODEL))
                .isEqualTo("0e42774508bda3ae.spec-answer@1.claude-sonnet-5-5");
        // Case, punctuation and the order of the documents do not make it a different question.
        assertThat(RecordedAnswerModel.fixtureKey("how long is the finish warranty", ROOF, MODEL)).startsWith("0e42774508bda3ae.");
        assertThat(RecordedAnswerModel.fixtureKey("q", List.of("b", "a"), MODEL))
                .isEqualTo(RecordedAnswerModel.fixtureKey("q", List.of("a", "b"), MODEL));
        // Another bid, or another model, is.
        assertThat(RecordedAnswerModel.fixtureKey("How long is the finish warranty?", List.of("f4a3b1da3f1c5268"), MODEL))
                .doesNotStartWith("0e42774508bda3ae.");
        assertThat(RecordedAnswerModel.fixtureKey("q", ROOF, "claude-opus-5-5")).endsWith(".claude-opus-5-5");
    }

    @Test
    void replaysTheBundledAnswers() {
        AnswerResponse warranty = replay("classpath:fixtures").answer("How long is the finish warranty?", ROOF, List.of());
        assertThat(warranty.answered()).isTrue();
        assertThat(warranty.answer()).contains("20 years");
        assertThat(warranty.citations()).extracting(AnswerResponse.Citation::quote).containsExactly("Manufacturer's 20 year finish warranty");

        AnswerResponse fireRating = replay("classpath:fixtures").answer("What is the fire rating of the roof panels?", ROOF, List.of());
        assertThat(fireRating.answered()).isFalse();
        assertThat(fireRating.citations()).isEmpty();
    }

    @Test
    void theSeededSetHoldsWrongAnswersForTheSameQuestions() {
        assertThat(replay("classpath:fixtures/seeded").answer("How long is the finish warranty?", ROOF, List.of()).answer())
                .contains("25 years");
    }

    @Test
    void replayFailsWithInstructionsWhenNothingWasRecorded() {
        assertThatThrownBy(() -> replay("classpath:fixtures").answer("What colour is the sky?", ROOF, List.of()))
                .isInstanceOf(FixtureMissingException.class).hasMessageContaining("LLM_MODE=live");
    }

    @Test
    void recordModeAsksOnceSavesTheAnswerAndReplaysItAfterThat() throws Exception {
        List<String> asked = new ArrayList<>();
        AnswerModel live = new AnswerModel() {
            @Override
            public String name() {
                return "anthropic";
            }

            @Override
            public String model() {
                return MODEL;
            }

            @Override
            public AnswerResponse answer(String question, List<String> scope, List<Hit> hits) {
                asked.add(question);
                return new AnswerResponse(true, "Blue.", List.of(new AnswerResponse.Citation(1, "the sky is blue")));
            }
        };
        RecordedAnswerModel recorder = new RecordedAnswerModel(RecordedAnswerModel.Mode.RECORD, new DefaultResourceLoader(),
                "classpath:fixtures", recordDir, MODEL, live, JSON);

        recorder.answer("What colour is the sky?", ROOF, List.of());
        AnswerResponse again = recorder.answer("What colour is the sky?", ROOF, List.of());

        assertThat(asked).hasSize(1);
        assertThat(recorder.name()).isEqualTo("record:anthropic");
        assertThat(again.citations()).hasSize(1);
        Path saved = recordDir.resolve("llm").resolve("answers")
                .resolve(RecordedAnswerModel.fixtureKey("What colour is the sky?", ROOF, MODEL) + ".json");
        assertThat(Files.readString(saved)).contains("\"handWritten\" : false").contains("\"promptVersion\" : \"spec-answer@1\"");
        assertThat(replay("classpath:fixtures").answer("What colour is the sky?", ROOF, List.of()).answer()).isEqualTo("Blue.");
    }

    @Test
    void aReplyThatBreaksTheShapeFailsLoudly() {
        assertThatThrownBy(() -> AnswerJson.parse("I cannot answer that.", JSON)).hasMessageContaining("No JSON object");
        assertThatThrownBy(() -> AnswerJson.parse("{\"answer\": \"x\"}", JSON)).hasMessageContaining("answered");
        assertThatThrownBy(() -> AnswerJson.parse("{\"answered\": true, \"answer\": \"x\", \"citations\": [{\"passage\": 0, \"quote\": \"abc\"}]}", JSON))
                .hasMessageContaining("citations");
        assertThat(AnswerJson.parse("```json\n{\"answered\": false, \"answer\": \"\", \"citations\": []}\n```", JSON).answered()).isFalse();
    }
}
