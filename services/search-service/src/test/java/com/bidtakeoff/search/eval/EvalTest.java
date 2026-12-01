package com.bidtakeoff.search.eval;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageBuilder;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.DefaultResourceLoader;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import com.bidtakeoff.common.text.Grounding;
import com.bidtakeoff.messaging.DocumentIngestedPayload;
import com.bidtakeoff.messaging.ProcessedEventRepository;
import com.bidtakeoff.search.answer.AnswerModel;
import com.bidtakeoff.search.answer.AnswerService;
import com.bidtakeoff.search.answer.AnswerViews.Answer;
import com.bidtakeoff.search.answer.AnswerViews.Status;
import com.bidtakeoff.search.answer.AnswerViews.VerifiedCitation;
import com.bidtakeoff.search.answer.RecordedAnswerModel;
import com.bidtakeoff.search.embed.LocalOnnxEmbedder;
import com.bidtakeoff.search.index.DocumentIngestedListener;
import com.bidtakeoff.search.keyword.KeywordSearch;
import com.bidtakeoff.search.passage.Passage;
import com.bidtakeoff.search.query.SearchService;
import com.bidtakeoff.search.query.SearchViews.Hit;
import com.bidtakeoff.search.query.SearchViews.Mode;
import com.bidtakeoff.search.query.SearchViews.Result;
import com.bidtakeoff.search.store.PassageStore;
import com.bidtakeoff.search.support.IntegrationTest;
import com.bidtakeoff.search.support.SamplePages;

import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * The search and answer evals, against the real pipeline: a real pgvector, the real embedding
 * model, and the service's own search and answer code. Only the chat model is replayed.
 *
 * The embedding model is downloaded on first use. Where that is not possible, hybrid search is
 * reported as not measured and only the keyword gate applies, unless EVAL_REQUIRE_HYBRID=true
 * (set in CI), which makes a missing model a failure.
 */
@IntegrationTest
@TestPropertySource(properties = {
        "app.embeddings.mode=local",
        "app.embeddings.cache-dir=target/embedding-model",
        "app.search.min-similarity=0.25"
})
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class EvalTest {

    private static final String ROOF = "samples/spec-07-41-13-roof-panels.pdf";
    private static final String SCAN = "samples/scan-07-42-13-wall-panels.pdf";
    private static final Map<String, String> DOCUMENT_IDS = Map.of(ROOF, "doc_48c79e3e2e", SCAN, "doc_f4a3b1da3f");
    private static final boolean REQUIRE_HYBRID = "true".equalsIgnoreCase(System.getenv("EVAL_REQUIRE_HYBRID"));
    private static final StringBuilder SEARCH_REPORT = new StringBuilder();
    private static final StringBuilder ANSWER_REPORT = new StringBuilder("# Answer eval\n\n");

    @Autowired
    DocumentIngestedListener listener;
    @Autowired
    SearchService search;
    @Autowired
    AnswerService answers;
    @Autowired
    AnswerModel answerModel;
    @Autowired
    PassageStore store;
    @Autowired
    ProcessedEventRepository processed;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    JsonMapper json;

    @MockitoBean
    RabbitTemplate rabbit;

    /** Null when every passage has a vector; otherwise why hybrid search cannot be measured. */
    private String hybridUnavailable;

    @BeforeEach
    void index() {
        if (store.documents().size() != 2) {
            jdbc.update("DELETE FROM search.document");
            processed.deleteAll();
            deliver(SamplePages.roof());
            deliver(SamplePages.scan());
        }
        hybridUnavailable = store.documents().stream().map(PassageStore.IndexedDocument::embeddingError)
                .filter(error -> error != null).findFirst().orElse(null);
        if (REQUIRE_HYBRID) {
            assertThat(hybridUnavailable).as("the embedding model must be available when EVAL_REQUIRE_HYBRID=true").isNull();
        }
    }

    private void deliver(DocumentIngestedPayload document) {
        listener.onDocumentIngested(MessageBuilder.withBody(json.writeValueAsString(document).getBytes(StandardCharsets.UTF_8))
                .setContentType("application/json").setMessageId(UUID.randomUUID().toString()).build());
    }

    // ---- Search ----

    record Expectation(String file, int page, String text) {
    }

    record SearchCase(String question, String kind, String file, List<Expectation> expect) {
        boolean paraphrase() {
            return "paraphrase".equals(kind);
        }
    }

    record SearchGolden(String notes, int k, double minRecall, double minParaphraseRecall, List<SearchCase> cases) {
    }

    record Ranks(SearchCase c, Integer keyword, Integer hybrid, Double similarity, String topKeyword, String topHybrid) {
    }

    @Test
    @Order(1)
    void searchFindsTheRightPassageForKeywordQuestionsAndWithVectorsForParaphrasesToo() throws IOException {
        SearchGolden golden = read("/evals/search-questions.json", SearchGolden.class);
        List<Passage> passages = store.passages(null);
        List<Ranks> results = new ArrayList<>();
        for (SearchCase c : golden.cases()) {
            List<Passage> keywordTop = KeywordSearch.rank(passages, c.question(), golden.k()).stream()
                    .map(ranked -> passages.get(ranked.index())).toList();
            Integer keywordRank = rank(keywordTop.stream()
                    .map(p -> new Found(p.documentId(), p.page(), p.text())).toList(), c);

            Integer hybridRank = null;
            Double similarity = null;
            String topHybrid = "-";
            if (hybridUnavailable == null) {
                Result result = search.search(c.question(), null, golden.k());
                assertThat(result.mode()).as("hybrid search fell back for \"%s\": %s", c.question(), result.fallbackReason())
                        .isEqualTo(Mode.HYBRID);
                hybridRank = rank(result.hits().stream().map(h -> new Found(h.documentId(), h.page(), h.text())).toList(), c);
                if (hybridRank != null) {
                    similarity = result.hits().get(hybridRank - 1).retrieval().similarity();
                }
                topHybrid = result.hits().isEmpty() ? "-" : describe(result.hits().get(0));
            }
            results.add(new Ranks(c, keywordRank, hybridRank, similarity,
                    keywordTop.isEmpty() ? "-" : keywordTop.get(0).filename() + " p" + keywordTop.get(0).page() + ": " + keywordTop.get(0).heading(),
                    topHybrid));
        }

        List<Ranks> keywordCases = results.stream().filter(r -> !r.c().paraphrase()).toList();
        List<Ranks> paraphrases = results.stream().filter(r -> r.c().paraphrase()).toList();
        double keywordRecall = recall(keywordCases.stream().map(Ranks::keyword).toList());
        double keywordOnParaphrases = recall(paraphrases.stream().map(Ranks::keyword).toList());
        double hybridRecall = recall(keywordCases.stream().map(Ranks::hybrid).toList());
        double hybridOnParaphrases = recall(paraphrases.stream().map(Ranks::hybrid).toList());
        boolean hybridMeasured = hybridUnavailable == null;
        boolean passed = keywordRecall >= golden.minRecall()
                && (!hybridMeasured || (hybridRecall >= golden.minRecall() && hybridOnParaphrases >= golden.minParaphraseRecall()));

        SEARCH_REPORT.append("# Search eval: ").append(passed ? "PASS" : "FAIL").append("\n\n")
                .append(golden.cases().size()).append(" questions over both sample documents at once. A question passes when one of the top ")
                .append(golden.k()).append(" passages is on the expected page and contains the expected text.\n\n")
                .append("| Search | Keyword questions recall@").append(golden.k()).append(" | MRR | Paraphrase questions recall@").append(golden.k()).append(" |\n|---|---|---|---|\n")
                .append("| Keyword only (BM25) | ").append(percent(keywordRecall)).append(" (min ").append(percent(golden.minRecall())).append(") | ")
                .append(mrr(keywordCases.stream().map(Ranks::keyword).toList())).append(" | ").append(percent(keywordOnParaphrases)).append(" (not gated) |\n");
        if (hybridMeasured) {
            SEARCH_REPORT.append("| Hybrid (BM25 + ").append(LocalOnnxEmbedder.MODEL).append(", rank fusion) | ").append(percent(hybridRecall))
                    .append(" (min ").append(percent(golden.minRecall())).append(") | ").append(mrr(keywordCases.stream().map(Ranks::hybrid).toList()))
                    .append(" | ").append(percent(hybridOnParaphrases)).append(" (min ").append(percent(golden.minParaphraseRecall())).append(") |\n");
        } else {
            SEARCH_REPORT.append("| Hybrid | not measured | - | not measured |\n\nHybrid search was not measured: ").append(hybridUnavailable).append("\n");
        }
        SEARCH_REPORT.append("\nParaphrase questions avoid the document's own words on purpose (\"guarantee\" for \"warranty\"). "
                + "Keyword search cannot find them; that gap is what the vectors are for.\n\n")
                .append("| Question | Kind | Keyword rank | Hybrid rank | Similarity | Top hybrid hit |\n|---|---|---|---|---|---|\n");
        for (Ranks r : results) {
            SEARCH_REPORT.append("| ").append(r.c().question()).append(" | ").append(r.c().paraphrase() ? "paraphrase" : "keyword").append(" | ")
                    .append(r.keyword() == null ? "not found" : r.keyword()).append(" | ")
                    .append(!hybridMeasured ? "-" : r.hybrid() == null ? "not found" : String.valueOf(r.hybrid())).append(" | ")
                    .append(r.similarity() == null ? "-" : String.format(java.util.Locale.ROOT, "%.2f", r.similarity())).append(" | ")
                    .append((hybridMeasured ? r.topHybrid() : r.topKeyword()).replace("|", "\\|")).append(" |\n");
        }

        assertThat(keywordRecall).as("keyword recall on keyword questions").isGreaterThanOrEqualTo(golden.minRecall());
        if (hybridMeasured) {
            // Adding vectors must not cost exact matches their place, and must find the paraphrases.
            assertThat(hybridRecall).as("hybrid recall on keyword questions").isGreaterThanOrEqualTo(golden.minRecall());
            assertThat(hybridOnParaphrases).as("hybrid recall on paraphrases").isGreaterThanOrEqualTo(golden.minParaphraseRecall());
            assertThat(hybridOnParaphrases).isGreaterThan(keywordOnParaphrases);
        }
    }

    record Found(String documentId, int page, String text) {
    }

    private static Integer rank(List<Found> hits, SearchCase c) {
        for (int i = 0; i < hits.size(); i++) {
            Found hit = hits.get(i);
            boolean right = c.expect().stream().anyMatch(e -> hit.documentId().equals(DOCUMENT_IDS.get(e.file() == null ? c.file() : e.file()))
                    && e.page() == hit.page() && Grounding.normalize(hit.text()).contains(Grounding.normalize(e.text())));
            if (right) {
                return i + 1;
            }
        }
        return null;
    }

    // ---- Answers ----

    record Cite(int page, String text) {
    }

    record Expect(String status, List<String> answerIncludes, List<Cite> cite) {
    }

    record AnswerCase(String question, String requires, String file, Expect expect) {
    }

    record AnswerGolden(String notes, double minCorrect, int maxWrongAnswers, List<AnswerCase> cases) {
    }

    record Verdict(String verdict, String detail) {
    }

    record AnswerSummary(int scored, int correct, int wrong, int caught, String markdown) {
    }

    @Test
    @Order(2)
    void recordedAnswersAreCorrectAndVerifiedAgainstWhatWasRetrieved() throws IOException {
        AnswerSummary summary = runAnswers(answers, answerModel.name(),
                "The service's own answer pipeline, with the chat model replayed. **The replayed answers are hand-written "
                        + "seeds, not model output**: they prove retrieval and the checks, not the model. Record real ones with LLM_MODE=record.");
        ANSWER_REPORT.append(summary.markdown());

        assertThat(summary.wrong()).as("wrong answers returned as answered").isZero();
        assertThat((double) summary.correct() / summary.scored()).isGreaterThanOrEqualTo(0.8);
    }

    @Test
    @Order(3)
    void seededWrongAnswersNeverComeBackAsAnswered() throws IOException {
        AnswerService seeded = new AnswerService(search, store, new RecordedAnswerModel(RecordedAnswerModel.Mode.REPLAY,
                new DefaultResourceLoader(), "classpath:fixtures/seeded", Path.of("target/no-recordings"), "claude-sonnet-5-5", null, json), 5);
        AnswerSummary summary = runAnswers(seeded, "replay:fixtures/seeded",
                "The same questions with hand-written wrong answers: a changed number, an invented fact with an invented quote, "
                        + "a wrong value with a quote that is not in the document. This run is about the checks: none may come back as answered.");
        ANSWER_REPORT.append(summary.markdown().replace("## Recorded answers", "## Seeded wrong answers"));

        assertThat(summary.wrong()).as("wrong answers returned as answered").isZero();
        assertThat(summary.caught()).isGreaterThanOrEqualTo(3);
    }

    private AnswerSummary runAnswers(AnswerService service, String provider, String about) throws IOException {
        AnswerGolden golden = read("/evals/answer-questions.json", AnswerGolden.class);
        StringBuilder rows = new StringBuilder();
        int scored = 0;
        int correct = 0;
        int wrong = 0;
        int caught = 0;
        for (AnswerCase c : golden.cases()) {
            String file = c.file().substring(c.file().lastIndexOf('/') + 1);
            if ("hybrid".equals(c.requires()) && hybridUnavailable != null) {
                rows.append("| ").append(c.question()).append(" | ").append(file).append(" | ").append(c.expect().status())
                        .append(" | - | skipped | Needs the embedding model to retrieve the passage |\n");
                continue;
            }
            Answer answer = service.ask(c.question(), DOCUMENT_IDS.get(c.file()));
            Verdict verdict = judge(c, answer);
            scored++;
            correct += verdict.verdict().equals("correct") ? 1 : 0;
            wrong += verdict.verdict().equals("wrong") ? 1 : 0;
            caught += verdict.verdict().equals("caught") ? 1 : 0;
            rows.append("| ").append(c.question()).append(" | ").append(file).append(" | ").append(c.expect().status()).append(" | ")
                    .append(answer.status().name().toLowerCase()).append(" | ").append(verdict.verdict()).append(" | ")
                    .append(verdict.detail().replace("|", "\\|")).append(" |\n");
        }
        String markdown = "## Recorded answers: " + (wrong == 0 ? "PASS" : "FAIL") + "\n\n" + about + "\n\n"
                + "Correct: " + correct + "/" + scored + " · caught by the checks: " + caught
                + " · wrong answers returned as answered: " + wrong + " (must be 0)  \n"
                + "Retrieval: " + (hybridUnavailable == null ? "hybrid" : "keyword only (" + hybridUnavailable + ")")
                + " · Answers: " + provider + "\n\n"
                + "| Question | Document | Expected | Got | Verdict | Detail |\n|---|---|---|---|---|---|\n" + rows + "\n";
        return new AnswerSummary(scored, correct, wrong, caught, markdown);
    }

    /**
     * correct; missed (declined or flagged a good answer: costs time); caught (a bad answer, flagged
     * as unverified); wrong (a bad answer returned as answered: must never happen).
     */
    private static Verdict judge(AnswerCase c, Answer answer) {
        boolean expectNothing = "not_in_documents".equals(c.expect().status());
        if (expectNothing) {
            return switch (answer.status()) {
                case NOT_IN_DOCUMENTS -> new Verdict("correct", "Declined, as it should");
                case UNVERIFIED -> new Verdict("caught", "Answered without support, flagged: " + String.join(" ", answer.problems()));
                case ANSWERED -> new Verdict("wrong", "Answered a question the document does not answer");
            };
        }
        if (answer.status() == Status.NOT_IN_DOCUMENTS) {
            return new Verdict("missed", "Declined although the document has the answer");
        }
        String text = " " + Grounding.normalize(answer.answer() == null ? "" : answer.answer()) + " ";
        List<String> missing = c.expect().answerIncludes() == null ? List.of()
                : c.expect().answerIncludes().stream().filter(s -> !text.contains(" " + Grounding.normalize(s) + " ")).toList();
        // A verified quote counts when it comes from a retrieved passage that holds the expected text.
        List<Hit> expectedHits = answer.hits().stream().filter(hit -> c.expect().cite() != null && c.expect().cite().stream()
                .anyMatch(e -> e.page() == hit.page() && Grounding.normalize(hit.text()).contains(Grounding.normalize(e.text())))).toList();
        boolean cited = answer.citations().stream().anyMatch(citation -> citation.verified()
                && expectedHits.stream().anyMatch(hit -> hit.passageId().equals(citation.passageId())));
        boolean valuesRight = missing.isEmpty() && cited;
        if (answer.status() == Status.UNVERIFIED) {
            return new Verdict(valuesRight ? "missed" : "caught", "Flagged: " + String.join(" ", answer.problems()));
        }
        if (!valuesRight) {
            return new Verdict("wrong", "Returned as answered, but " + (missing.isEmpty() ? "no verified quote from the expected passage"
                    : "the answer lacks \"" + String.join("\", \"", missing) + "\""));
        }
        return new Verdict("correct", "Cited p" + answer.citations().stream().filter(VerifiedCitation::verified).findFirst().orElseThrow().page());
    }

    // ---- Shared ----

    private <T> T read(String resource, Class<T> type) throws IOException {
        try (InputStream in = EvalTest.class.getResourceAsStream(resource)) {
            return json.readValue(in, type);
        }
    }

    private static String describe(Hit hit) {
        return hit.filename() + " p" + hit.page() + ": " + hit.heading();
    }

    private static double recall(List<Integer> ranks) {
        return ranks.isEmpty() ? 1 : (double) ranks.stream().filter(rank -> rank != null).count() / ranks.size();
    }

    private static String mrr(List<Integer> ranks) {
        double sum = ranks.stream().mapToDouble(rank -> rank == null ? 0 : 1.0 / rank).sum();
        return String.format(java.util.Locale.ROOT, "%.2f", ranks.isEmpty() ? 1 : sum / ranks.size());
    }

    private static String percent(double value) {
        return Math.round(value * 100) + "%";
    }

    @AfterAll
    static void writeReports() throws IOException {
        Path dir = Path.of("target", "eval-reports");
        Files.createDirectories(dir);
        Files.writeString(dir.resolve("search.md"), SEARCH_REPORT.toString());
        Files.writeString(dir.resolve("answers.md"), ANSWER_REPORT.toString());
        System.out.println("=====EVAL-REPORT search=====\n" + SEARCH_REPORT + "=====END-EVAL-REPORT=====");
        System.out.println("=====EVAL-REPORT answers=====\n" + ANSWER_REPORT + "=====END-EVAL-REPORT=====");
    }
}
