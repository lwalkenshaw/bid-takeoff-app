package com.bidtakeoff.search;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.nullValue;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageBuilder;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import com.bidtakeoff.messaging.DocumentIngestedPayload;
import com.bidtakeoff.messaging.ProcessedEventRepository;
import com.bidtakeoff.search.index.DocumentIngestedListener;
import com.bidtakeoff.search.support.FakeEmbedder;
import com.bidtakeoff.search.support.IntegrationTest;
import com.bidtakeoff.search.support.SamplePages;

import tools.jackson.databind.json.JsonMapper;

/** From a document.ingested message to a verified answer, through the real API and a real pgvector. */
@IntegrationTest
@Import(SearchFlowTest.Embedding.class)
class SearchFlowTest {

    private static final String ROOF = "doc_48c79e3e2e";
    private static final String SCAN = "doc_f4a3b1da3f";

    @TestConfiguration(proxyBeanMethods = false)
    static class Embedding {
        @Bean
        FakeEmbedder fakeEmbedder() {
            return new FakeEmbedder();
        }
    }

    @Autowired
    WebApplicationContext context;
    @Autowired
    DocumentIngestedListener listener;
    @Autowired
    ProcessedEventRepository processed;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    FakeEmbedder embedder;
    @Autowired
    com.bidtakeoff.search.index.DocumentIndexer indexer;
    @Autowired
    com.bidtakeoff.search.store.PassageStore store;
    @Autowired
    JsonMapper json;

    @MockitoBean
    RabbitTemplate rabbit;

    MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        embedder.failWith(false);
        jdbc.update("DELETE FROM search.document");
        processed.deleteAll();
        deliver(UUID.randomUUID(), SamplePages.roof());
        deliver(UUID.randomUUID(), SamplePages.scan());
    }

    private static RequestPostProcessor estimator() {
        return jwt().authorities(new SimpleGrantedAuthority("ROLE_estimator"));
    }

    private void deliver(UUID eventId, DocumentIngestedPayload document) {
        Message message = MessageBuilder.withBody(json.writeValueAsString(document).getBytes(StandardCharsets.UTF_8))
                .setContentType("application/json").setMessageId(eventId.toString()).build();
        listener.onDocumentIngested(message);
    }

    private ResultActions search(String query, String documentId) throws Exception {
        var request = get("/api/search/passages").param("q", query).with(estimator());
        return mvc.perform(documentId == null ? request : request.param("documentId", documentId)).andExpect(status().isOk());
    }

    private ResultActions ask(String question, String documentId) throws Exception {
        String body = json.writeValueAsString(documentId == null ? Map.of("question", question)
                : Map.of("question", question, "documentId", documentId));
        return mvc.perform(post("/api/search/ask").with(estimator()).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    @Test
    void anIngestedDocumentIsSplitIntoPassagesAndEveryPassageGetsAVector() throws Exception {
        mvc.perform(get("/api/search/documents").with(estimator()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].id").value(ROOF))
                .andExpect(jsonPath("$[0].filename").value("spec-07-41-13-roof-panels.pdf"))
                .andExpect(jsonPath("$[0].passages").value(20))
                .andExpect(jsonPath("$[0].embedded").value(20))
                .andExpect(jsonPath("$[0].embeddingError").value(nullValue()));
    }

    @Test
    void aKeywordQuestionIsFoundByBothRankingsAndSaysSo() throws Exception {
        search("How long is the finish warranty?", null)
                .andExpect(jsonPath("$.mode").value("HYBRID"))
                .andExpect(jsonPath("$.fallbackReason").value(nullValue()))
                .andExpect(jsonPath("$.hits[0].heading").value(startsWith("1.4 WARRANTY")))
                .andExpect(jsonPath("$.hits[0].documentId").value(ROOF))
                .andExpect(jsonPath("$.hits[0].page").value(1))
                .andExpect(jsonPath("$.hits[0].section").value("07 41 13"))
                .andExpect(jsonPath("$.hits[0].matched").value(hasItem("warranty")))
                .andExpect(jsonPath("$.hits[0].retrieval.keywordRank").value(1))
                .andExpect(jsonPath("$.hits[0].retrieval.vectorRank").isNumber())
                .andExpect(jsonPath("$.hits[0].retrieval.similarity").isNumber());
    }

    @Test
    @SuppressWarnings("unchecked")
    void aParaphraseIsFoundByTheVectorRankingAlone() throws Exception {
        // "guarantee" appears nowhere in the documents; only its meaning matches "warranty".
        String body = mvc.perform(get("/api/search/passages").param("q", "guarantee").param("limit", "20").with(estimator()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.mode").value("HYBRID"))
                .andReturn().getResponse().getContentAsString();

        List<Map<String, Object>> hits = (List<Map<String, Object>>) json.readValue(body, Map.class).get("hits");
        Map<String, Object> warranty = hits.stream()
                .filter(hit -> ((String) hit.get("heading")).startsWith("1.4 WARRANTY")).findFirst().orElseThrow();
        Map<String, Object> retrieval = (Map<String, Object>) warranty.get("retrieval");
        assertThat(retrieval.get("keywordRank")).isNull();
        assertThat(retrieval.get("vectorRank")).isNotNull();
        assertThat((List<String>) warranty.get("matched")).isEmpty();
        // No keyword ranking found anything, so every hit came from the vectors.
        assertThat(hits).allSatisfy(hit -> assertThat(((Map<String, Object>) hit.get("retrieval")).get("keywordRank")).isNull());
    }

    @Test
    void aSearchCanBeLimitedToOneDocument() throws Exception {
        search("panels", SCAN)
                .andExpect(jsonPath("$.hits.length()").value(org.hamcrest.Matchers.greaterThan(0)))
                .andExpect(jsonPath("$.hits[*].documentId").value(org.hamcrest.Matchers.everyItem(org.hamcrest.Matchers.is(SCAN))));
        mvc.perform(get("/api/search/passages").param("q", "panels").param("documentId", "doc_nope").with(estimator()))
                .andExpect(status().isNotFound());
    }

    @Test
    void whenEmbeddingFailsSearchFallsBackToKeywordsAndSaysWhy() throws Exception {
        embedder.failWith(true);

        search("How long is the finish warranty?", null)
                .andExpect(jsonPath("$.mode").value("KEYWORD"))
                .andExpect(jsonPath("$.fallbackReason").value(containsString("not reachable")))
                .andExpect(jsonPath("$.hits[0].heading").value(startsWith("1.4 WARRANTY")))
                .andExpect(jsonPath("$.hits[0].retrieval.vectorRank").value(nullValue()));
    }

    @Test
    void aDocumentIndexedWhileEmbeddingIsDownStillGetsItsPassages() throws Exception {
        jdbc.update("DELETE FROM search.document");
        embedder.failWith(true);
        deliver(UUID.randomUUID(), SamplePages.roof());

        mvc.perform(get("/api/search/documents").with(estimator()))
                .andExpect(jsonPath("$[0].passages").value(20))
                .andExpect(jsonPath("$[0].embedded").value(0))
                .andExpect(jsonPath("$[0].embeddingError").value(containsString("not reachable")));
    }

    @Test
    void aDocumentIndexedWithoutVectorsGetsThemOnceTheModelIsBack() throws Exception {
        jdbc.update("DELETE FROM search.document");
        embedder.failWith(true);
        deliver(UUID.randomUUID(), SamplePages.roof());
        assertThat(indexer.embedMissing()).isZero(); // still down: nothing repaired, nothing lost

        embedder.failWith(false);
        assertThat(indexer.embedMissing()).isEqualTo(1);

        mvc.perform(get("/api/search/documents").with(estimator()))
                .andExpect(jsonPath("$[0].embedded").value(20))
                .andExpect(jsonPath("$[0].embeddingError").value(nullValue()));
        search("guarantee", null).andExpect(jsonPath("$.mode").value("HYBRID"));
        assertThat(indexer.embedMissing()).isZero();
    }

    @Test
    void aVectorSearchLimitedToOneDocumentStillReturnsAsManyPassagesAsAskedFor() {
        // The scan's passages are a minority of the index; the filter must not starve the result.
        float[] query = embedder.embed(java.util.List.of("insulated metal wall panels")).get(0);

        assertThat(store.nearest("fake-words", query, SCAN, 5)).hasSize(5);
    }

    @Test
    void theSameEventDeliveredTwiceIsIndexedOnce() {
        UUID eventId = UUID.randomUUID();
        jdbc.update("DELETE FROM search.document");
        deliver(eventId, SamplePages.roof());
        jdbc.update("UPDATE search.document SET filename = 'marker.pdf' WHERE id = ?", ROOF);

        deliver(eventId, SamplePages.roof());

        // A second run would have replaced the row and lost the marker.
        assertThat(jdbc.queryForObject("SELECT filename FROM search.document WHERE id = ?", String.class, ROOF)).isEqualTo("marker.pdf");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM search.passage", Integer.class)).isEqualTo(20);
    }

    @Test
    void anAnswerIsReturnedOnlyWithAQuoteFoundInARetrievedPassage() throws Exception {
        ask("How long is the finish warranty?", ROOF)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ANSWERED"))
                .andExpect(jsonPath("$.answer").value(containsString("20 years")))
                .andExpect(jsonPath("$.problems.length()").value(0))
                .andExpect(jsonPath("$.citations[0].verified").value(true))
                .andExpect(jsonPath("$.citations[0].page").value(1))
                .andExpect(jsonPath("$.citations[0].heading").value(startsWith("1.4 WARRANTY")))
                .andExpect(jsonPath("$.citations[0].quote").value("Manufacturer's 20 year finish warranty"))
                .andExpect(jsonPath("$.searchMode").value("HYBRID"))
                .andExpect(jsonPath("$.provider").value("replay:fixtures"))
                .andExpect(jsonPath("$.promptVersion").value("spec-answer@1"));
    }

    @Test
    void anAnswerFromAnOcrPageQuotesTheTextAsItWasRead() throws Exception {
        ask("How thick are the insulated wall panels?", SCAN)
                .andExpect(jsonPath("$.status").value("ANSWERED"))
                .andExpect(jsonPath("$.citations[0].quote").value("3 in. thick toamed-insulation-core panels"))
                .andExpect(jsonPath("$.citations[0].verified").value(true));
    }

    @Test
    void aQuestionTheDocumentDoesNotAnswerComesBackAsNotInTheDocuments() throws Exception {
        ask("What is the fire rating of the roof panels?", ROOF)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("NOT_IN_DOCUMENTS"))
                .andExpect(jsonPath("$.answer").value(nullValue()))
                .andExpect(jsonPath("$.citations.length()").value(0));
    }

    @Test
    void aQuestionWithNoRecordedAnswerSaysHowToAskItForReal() throws Exception {
        ask("What colour are the roof panels?", ROOF)
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.detail").value(containsString("LLM_MODE=live")));
    }

    @Test
    void badRequestsAreRefusedAndEveryRouteNeedsTheEstimatorRole() throws Exception {
        mvc.perform(get("/api/search/passages").param("q", "  ").with(estimator())).andExpect(status().isBadRequest());
        mvc.perform(post("/api/search/ask").with(estimator()).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/search/passages").param("q", "warranty")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/search/ask").with(jwt().authorities(new SimpleGrantedAuthority("ROLE_viewer")))
                .contentType(MediaType.APPLICATION_JSON).content("{\"question\": \"x\"}")).andExpect(status().isForbidden());
    }
}
