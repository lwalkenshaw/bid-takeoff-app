package com.bidtakeoff.extraction.llm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.core.io.DefaultResourceLoader;

import com.bidtakeoff.extraction.model.Flag;
import com.bidtakeoff.extraction.model.FlagCode;
import com.bidtakeoff.extraction.support.SamplePages;
import com.bidtakeoff.extraction.validate.TakeoffValidator;
import com.bidtakeoff.messaging.DocumentIngestedPayload.Page;

import tools.jackson.databind.json.JsonMapper;

/**
 * Replays the responses bundled with the service through the same checks production uses.
 * fixtures/llm holds real Claude responses; fixtures/seeded holds hand-written model mistakes.
 */
class RecordedExtractorTest {

    private static final String MODEL = "claude-sonnet-5-5";
    private static final JsonMapper JSON = JsonMapper.builder().build();

    @TempDir
    Path recordDir;

    private RecordedExtractor replay(String location) {
        return new RecordedExtractor(RecordedExtractor.Mode.REPLAY, new DefaultResourceLoader(), location, recordDir, MODEL, null, JSON);
    }

    private TakeoffValidator.Result check(String location, String sha) {
        List<Page> pages = SamplePages.pages(sha);
        ExtractionResponse response = replay(location).extract(sha, pages);
        return TakeoffValidator.validate(response.items(), pages, TakeoffValidator.Options.defaults(), "doc");
    }

    private static List<FlagCode> codes(TakeoffValidator.ValidatedItem item) {
        return item.flags().stream().map(Flag::code).toList();
    }

    @Test
    void theRecordedResponseForTheCleanSpecIsFullyGrounded() {
        TakeoffValidator.Result result = check("classpath:fixtures", SamplePages.ROOF_SHA);

        assertThat(result.rejected()).isEmpty();
        assertThat(result.items()).extracting(item -> item.item().itemRef()).containsExactly("R-1", "R-2", "R-3", "F-1", "ALT-2");
        assertThat(result.items()).extracting(item -> item.item().quantity()).containsExactly(12450.0, 310.0, 640.0, 420.0, 85.0);
        assertThat(result.items()).allSatisfy(item -> assertThat(item.flags()).noneMatch(Flag::blocking));
        assertThat(codes(result.items().get(4))).contains(FlagCode.ALTERNATE);
    }

    @Test
    void theRecordedResponseForTheScanIsAcceptedButFlaggedForAPersonToConfirm() {
        TakeoffValidator.Result result = check("classpath:fixtures", SamplePages.SCAN_SHA);

        assertThat(result.items()).extracting(item -> item.item().quantity()).containsExactly(8200.0, 2350.0);
        assertThat(result.items()).allSatisfy(item -> {
            assertThat(codes(item)).contains(FlagCode.QTY_OCR_AMBIGUOUS, FlagCode.LOW_OCR_CONFIDENCE);
            assertThat(item.flags()).noneMatch(Flag::blocking);
        });
    }

    @Test
    void theSeededMistakesOnTheSpecAreCaughtAnInventedItemIsBlockedAndAMalformedOneRejected() {
        TakeoffValidator.Result result = check("classpath:fixtures/seeded", SamplePages.ROOF_SHA);

        assertThat(result.rejected()).hasSize(1);
        assertThat(String.join(" ", result.rejected().get(0).reasons())).contains("specSection").contains("quantity");
        TakeoffValidator.ValidatedItem invented = result.items().stream()
                .filter(item -> item.item().description().startsWith("Box gutter")).findFirst().orElseThrow();
        assertThat(codes(invented)).contains(FlagCode.UNGROUNDED);
        // The five real rows are untouched by the two bad ones.
        assertThat(result.items().stream().filter(item -> item.flags().stream().noneMatch(Flag::blocking))).hasSize(5);
    }

    @Test
    void theSeededGuessOnAGarbledScanRowIsBlockedBecauseTheNumberIsNotInTheQuote() {
        TakeoffValidator.Result result = check("classpath:fixtures/seeded", SamplePages.SCAN_SHA);

        TakeoffValidator.ValidatedItem guessed = result.items().stream()
                .filter(item -> item.item().quantity() == 400).findFirst().orElseThrow();
        assertThat(codes(guessed)).contains(FlagCode.QTY_NOT_IN_SOURCE);
        assertThat(guessed.flags()).anyMatch(Flag::blocking);
    }

    @Test
    void replayFailsWithInstructionsWhenNothingWasRecordedForADocument() {
        assertThatThrownBy(() -> replay("classpath:fixtures").extract("0".repeat(64), List.of()))
                .isInstanceOf(FixtureMissingException.class).hasMessageContaining("LLM_MODE=live");
    }

    @Test
    void recordModeCallsTheModelOnceSavesTheResponseAndReplaysItAfterThat() throws Exception {
        List<String> calls = new ArrayList<>();
        TakeoffExtractor live = new TakeoffExtractor() {
            @Override
            public String name() {
                return "anthropic";
            }

            @Override
            public String model() {
                return MODEL;
            }

            @Override
            public ExtractionResponse extract(String sha, List<Page> pages) {
                calls.add(sha);
                return new ExtractionResponse(List.of(Map.of("itemRef", "X-1")), List.of("a note"));
            }
        };
        String sha = "a".repeat(64);
        RecordedExtractor recorder = new RecordedExtractor(RecordedExtractor.Mode.RECORD, new DefaultResourceLoader(),
                "classpath:fixtures", recordDir, MODEL, live, JSON);

        recorder.extract(sha, List.of());
        ExtractionResponse again = recorder.extract(sha, List.of());

        assertThat(calls).hasSize(1);
        assertThat(recorder.name()).isEqualTo("record:anthropic");
        assertThat(again.notes()).containsExactly("a note");
        Path saved = recordDir.resolve("llm").resolve("aaaaaaaaaaaaaaaa.takeoff-extract@1.claude-sonnet-5-5.json");
        assertThat(Files.readString(saved)).contains("\"handWritten\" : false").contains("\"promptVersion\" : \"takeoff-extract@1\"");
        // A fresh replay-only extractor pointed at the same folder finds the recording too.
        assertThat(replay("classpath:fixtures").extract(sha, List.of()).items()).hasSize(1);
    }

    @Test
    void theFixtureKeyChangesWithTheDocumentAndTheModel() {
        assertThat(RecordedExtractor.fixtureKey(SamplePages.ROOF_SHA, MODEL)).isEqualTo("48c79e3e2e269c1b.takeoff-extract@1.claude-sonnet-5-5");
        assertThat(RecordedExtractor.fixtureKey(SamplePages.ROOF_SHA, "claude-opus-5-5")).endsWith(".claude-opus-5-5");
        assertThat(RecordedExtractor.fixtureKey(SamplePages.ROOF_SHA, "some/odd model")).endsWith(".some_odd_model");
    }
}
