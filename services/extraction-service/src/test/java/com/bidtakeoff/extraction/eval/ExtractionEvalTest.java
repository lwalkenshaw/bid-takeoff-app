package com.bidtakeoff.extraction.eval;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.DefaultResourceLoader;

import com.bidtakeoff.extraction.llm.RecordedExtractor;

import tools.jackson.databind.json.JsonMapper;

/**
 * The extraction eval, run on every build from recorded model responses, so it needs no API key
 * and gives the same result every time. To score a different prompt or model, record new
 * responses (LLM_MODE=record) and run it again.
 */
class ExtractionEvalTest {

    private static final StringBuilder REPORT = new StringBuilder("# Extraction eval\n\n");

    private static ExtractionEval.Summary run(String fixtures) {
        return ExtractionEval.run(new RecordedExtractor(RecordedExtractor.Mode.REPLAY, new DefaultResourceLoader(), fixtures,
                Path.of("target/no-recordings"), "claude-sonnet-5-5", null, JsonMapper.builder().build()));
    }

    @Test
    void theRecordedModelResponsesMeetTheBarAndNothingWrongGetsThroughUnflagged() {
        ExtractionEval.Summary summary = run("classpath:fixtures");
        REPORT.append(ExtractionEval.markdown("Recorded Claude responses",
                "Real model output for the two sample documents, replayed. The scan's last two rows are too damaged "
                        + "to read, and the model left them out instead of guessing: that is the recall it costs.",
                summary));

        assertThat(summary.silentErrors()).as("wrong items with no blocking flag").isZero();
        assertThat(summary.recall()).isGreaterThanOrEqualTo(ExtractionEval.MIN_RECALL);
        assertThat(summary.rawPrecision()).isEqualTo(1.0);
        assertThat(summary.falseAlarms()).isZero();
        assertThat(summary.passed()).isTrue();
    }

    @Test
    void theSeededMistakesAreAllCaughtByTheChecks() {
        ExtractionEval.Summary summary = run("classpath:fixtures/seeded");
        REPORT.append(ExtractionEval.markdown("Seeded mistakes",
                "Hand-written responses containing the mistakes a model makes: an invented item, a guessed quantity "
                        + "on an unreadable row, a malformed item. This run is about the checks, not the model: every "
                        + "wrong item must be blocked or rejected.",
                summary));

        assertThat(summary.silentErrors()).as("wrong items with no blocking flag").isZero();
        assertThat(summary.caughtErrors()).isGreaterThanOrEqualTo(2);
        assertThat(summary.cases().get(0).rejectedBySchema()).isEqualTo(1);
        // The mistakes do not cost the correct rows anything.
        assertThat(summary.falseAlarms()).isZero();
        assertThat(summary.recall()).isGreaterThanOrEqualTo(ExtractionEval.MIN_RECALL);
    }

    @AfterAll
    static void writeReport() throws IOException {
        Path file = Path.of("target", "eval-reports", "extraction.md");
        Files.createDirectories(file.getParent());
        Files.writeString(file, REPORT.toString());
        System.out.println("=====EVAL-REPORT extraction=====\n" + REPORT + "=====END-EVAL-REPORT=====");
    }
}
