package com.bidtakeoff.extraction.takeoff;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageBuilder;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import com.bidtakeoff.extraction.Json;
import com.bidtakeoff.extraction.model.ItemStatus;
import com.bidtakeoff.extraction.support.IntegrationTest;
import com.bidtakeoff.extraction.support.SamplePages;
import com.bidtakeoff.messaging.DocumentIngestedPayload;
import com.bidtakeoff.messaging.Events;
import com.bidtakeoff.messaging.OutboxEvent;
import com.bidtakeoff.messaging.OutboxRepository;
import com.bidtakeoff.messaging.ProcessedEventRepository;
import com.bidtakeoff.messaging.TakeoffApprovedPayload;

/** From a document.ingested message to an approved takeoff in the outbox, through the real API. */
@IntegrationTest
class TakeoffFlowTest {

    private static final String ROOF = "doc_48c79e3e2e";
    private static final String SCAN = "doc_f4a3b1da3f";

    @Autowired
    WebApplicationContext context;
    @Autowired
    DocumentIngestedListener listener;
    @Autowired
    TakeoffRepository takeoffs;
    @Autowired
    TakeoffItemRepository items;
    @Autowired
    OutboxRepository outbox;
    @Autowired
    ProcessedEventRepository processed;
    @Autowired
    ExtractionRunner runner;
    @Autowired
    Json json;

    @MockitoBean
    RabbitTemplate rabbit;

    MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        items.deleteAll();
        takeoffs.deleteAll();
        outbox.deleteAll();
        processed.deleteAll();
    }

    private static RequestPostProcessor estimator() {
        // In production the name comes from preferred_username; the test token's name is its subject.
        return jwt().jwt(token -> token.subject("estimator"))
                .authorities(new SimpleGrantedAuthority("ROLE_estimator"));
    }

    private UUID deliver(DocumentIngestedPayload document) {
        UUID eventId = UUID.randomUUID();
        deliver(eventId, document);
        return eventId;
    }

    private void deliver(UUID eventId, DocumentIngestedPayload document) {
        Message message = MessageBuilder.withBody(json.write(document).getBytes(StandardCharsets.UTF_8))
                .setContentType("application/json").setMessageId(eventId.toString()).build();
        listener.onDocumentIngested(message);
    }

    private MockHttpServletRequestBuilder send(MockHttpServletRequestBuilder request, String body) {
        return request.with(estimator()).contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private String itemId(String documentId, String itemRef) {
        return items.findByDocumentIdOrderByPosition(documentId).stream()
                .filter(item -> itemRef.equals(item.getItemRef())).findFirst().orElseThrow().getId();
    }

    @Test
    void anIngestedDocumentBecomesATakeoffReadyForReview() throws Exception {
        deliver(SamplePages.roof());

        mvc.perform(get("/api/extraction/takeoffs/" + ROOF).with(estimator()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REVIEW"))
                .andExpect(jsonPath("$.filename").value("spec-07-41-13-roof-panels.pdf"))
                .andExpect(jsonPath("$.extraction.provider").value("replay:fixtures"))
                .andExpect(jsonPath("$.extraction.promptVersion").value("takeoff-extract@1"))
                .andExpect(jsonPath("$.items.length()").value(5))
                .andExpect(jsonPath("$.items[0].itemRef").value("R-1"))
                .andExpect(jsonPath("$.items[0].quantity").value(12450.0))
                .andExpect(jsonPath("$.items[0].status").value("READY"))
                .andExpect(jsonPath("$.items[0].source.page").value(3))
                .andExpect(jsonPath("$.items[4].isAlternate").value(true))
                .andExpect(jsonPath("$.items[4].status").value("NEEDS_REVIEW"));
    }

    @Test
    void theSameEventDeliveredTwiceIsHandledOnce() {
        UUID eventId = deliver(SamplePages.roof());
        String firstId = itemId(ROOF, "R-1");
        items.findById(firstId).ifPresent(item -> {
            item.setStatus(ItemStatus.APPROVED);
            items.save(item);
        });

        deliver(eventId, SamplePages.roof());

        // A second run would have replaced the items and thrown the approval away.
        assertThat(items.findById(firstId).orElseThrow().getStatus()).isEqualTo(ItemStatus.APPROVED);
        assertThat(items.count()).isEqualTo(5);
        assertThat(processed.count()).isEqualTo(1);
    }

    @Test
    void aSecondEventAboutTheSameDocumentDoesNotThrowAwayTheReview() {
        deliver(SamplePages.roof());
        String firstId = itemId(ROOF, "R-1");
        items.findById(firstId).ifPresent(item -> {
            item.setStatus(ItemStatus.APPROVED);
            items.save(item);
        });

        // A new event id, as when ingestion reads a document again after a restart.
        deliver(SamplePages.roof());

        assertThat(items.findById(firstId).orElseThrow().getStatus()).isEqualTo(ItemStatus.APPROVED);
        assertThat(processed.count()).isEqualTo(2);
    }

    @Test
    void anExtractionOrphanedByARestartIsRunAgainAndAFreshOneIsLeftAlone() throws Exception {
        java.time.Instant now = java.time.Instant.now();
        String pages = json.write(SamplePages.pages(SamplePages.ROOF_SHA));
        // EXTRACTING since an hour ago with nothing to show for it: whatever was running it is gone.
        takeoffs.save(new Takeoff(ROOF, "spec-07-41-13-roof-panels.pdf", SamplePages.ROOF_SHA, pages, now.minusSeconds(3600)));
        takeoffs.save(new Takeoff("doc_fresh", "fresh.pdf", "0".repeat(64), "[]", now));

        assertThat(runner.recoverStale()).isEqualTo(1);

        mvc.perform(get("/api/extraction/takeoffs/" + ROOF).with(estimator()))
                .andExpect(jsonPath("$.status").value("REVIEW"))
                .andExpect(jsonPath("$.items.length()").value(5));
        assertThat(takeoffs.findById("doc_fresh").orElseThrow().getStatus()).isEqualTo(TakeoffStatus.EXTRACTING);
        assertThat(runner.recoverStale()).isZero();
    }

    @Test
    void aDocumentWithNoRecordedResponseFailsWithAReasonAndCanBeSeen() throws Exception {
        deliver(new DocumentIngestedPayload("doc_unknown", "other.pdf", "0".repeat(64), List.of()));

        mvc.perform(get("/api/extraction/takeoffs/doc_unknown").with(estimator()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("FAILED"))
                .andExpect(jsonPath("$.error").value(org.hamcrest.Matchers.containsString("LLM_MODE")))
                .andExpect(jsonPath("$.items.length()").value(0));
    }

    @Test
    void anEditKeepsTheModelsValueAndSendsAReadyItemBackToReview() throws Exception {
        deliver(SamplePages.roof());
        String id = itemId(ROOF, "R-2");

        mvc.perform(send(patch("/api/extraction/takeoffs/" + ROOF + "/items/" + id), "{\"quantity\": 315, \"note\": \"measured on A-501\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[1].quantity").value(315.0))
                .andExpect(jsonPath("$.items[1].status").value("NEEDS_REVIEW"))
                .andExpect(jsonPath("$.items[1].edits.length()").value(1))
                .andExpect(jsonPath("$.items[1].edits[0].field").value("quantity"))
                .andExpect(jsonPath("$.items[1].edits[0].from").value(310.0))
                .andExpect(jsonPath("$.items[1].edits[0].to").value(315.0))
                .andExpect(jsonPath("$.items[1].edits[0].by").value("estimator"))
                .andExpect(jsonPath("$.items[1].edits[0].note").value("measured on A-501"));
    }

    @Test
    void anEditIsCheckedAsStrictlyAsTheModelsOutput() throws Exception {
        deliver(SamplePages.roof());
        String path = "/api/extraction/takeoffs/" + ROOF + "/items/" + itemId(ROOF, "R-2");

        mvc.perform(send(patch(path), "{\"quantity\": -5}")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("quantity")));
        mvc.perform(send(patch(path), "{\"unit\": \"furlongs\"}")).andExpect(status().isBadRequest());
        mvc.perform(send(patch(path), "{\"sourceQuote\": \"something else\"}")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("cannot be changed")));
        assertThat(items.findById(itemId(ROOF, "R-2")).orElseThrow().getQuantity()).isEqualTo(310.0);
    }

    @Test
    void aBlockedItemCannotBeApprovedUntilItIsCorrectedOrOverriddenWithANote() throws Exception {
        // The seeded scan response guesses a quantity for a garbled row, which the checks block.
        Takeoff takeoff = takeoffs.save(new Takeoff(SCAN, "scan.pdf", SamplePages.SCAN_SHA, json.write(SamplePages.pages(SamplePages.SCAN_SHA)), java.time.Instant.now()));
        seedBlockedItem(takeoff);
        String path = "/api/extraction/takeoffs/" + SCAN + "/items/" + SCAN + "-i1/approve";

        mvc.perform(post(path).with(estimator())).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("QTY_NOT_IN_SOURCE")));

        mvc.perform(send(post(path), "{\"note\": \"400 LF confirmed against drawing A-301\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].status").value("APPROVED"))
                .andExpect(jsonPath("$.items[0].edits[0].note").value("400 LF confirmed against drawing A-301"));
    }

    private void seedBlockedItem(Takeoff takeoff) {
        var pages = SamplePages.pages(SamplePages.SCAN_SHA);
        var raw = java.util.Map.<String, Object>of("itemRef", "W-3", "specSection", "07 42 13", "description", "Panel corner trim",
                "material", "galvanized_steel", "gauge", 24, "quantity", 400, "unit", "LF", "isAlternate", false,
                "source", java.util.Map.of("page", 1, "quote", "Panel corner trim 24"), "modelConfidence", 0.4);
        var result = com.bidtakeoff.extraction.validate.TakeoffValidator.validate(List.of(raw), pages,
                com.bidtakeoff.extraction.validate.TakeoffValidator.Options.defaults(), SCAN);
        var item = result.items().get(0);
        assertThat(item.flags()).anyMatch(flag -> flag.blocking());
        items.save(new TakeoffItemEntity(item.id(), SCAN, 1, item.item(), item.status(), json.write(item.flags())));
        takeoff.extracted("replay", "claude-sonnet-5-5", "takeoff-extract@1", java.time.Instant.now(), 1, "[]", "[]");
        takeoffs.save(takeoff);
    }

    @Test
    void anEditOnlyUnblocksAnItemWhenItActuallyFixesWhatWasWrong() throws Exception {
        deliver(SamplePages.roof());
        String item = "/api/extraction/takeoffs/" + ROOF + "/items/" + itemId(ROOF, "R-2");
        // Someone types a wrong quantity: the page says 310.
        mvc.perform(send(patch(item), "{\"quantity\": 3100}"))
                .andExpect(jsonPath("$.items[1].flags[*].code").value(org.hamcrest.Matchers.hasItem("QTY_NOT_IN_SOURCE")))
                .andExpect(jsonPath("$.items[1].status").value("NEEDS_REVIEW"));
        mvc.perform(post(item + "/approve").with(estimator())).andExpect(status().isBadRequest());

        // Changing some other field is an edit, but it fixes nothing, so the block stays.
        mvc.perform(send(patch(item), "{\"finish\": \"Matte\"}"))
                .andExpect(jsonPath("$.items[1].flags[*].code").value(org.hamcrest.Matchers.hasItem("QTY_NOT_IN_SOURCE")));
        mvc.perform(post(item + "/approve").with(estimator())).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("add a note")));

        // The correction is checked against the page like the model's output was, and passes.
        mvc.perform(send(patch(item), "{\"quantity\": 310}"))
                .andExpect(jsonPath("$.items[1].flags.length()").value(0))
                .andExpect(jsonPath("$.items[1].status").value("READY"))
                .andExpect(jsonPath("$.items[1].edits.length()").value(3));
        mvc.perform(post(item + "/approve").with(estimator())).andExpect(status().isOk())
                .andExpect(jsonPath("$.items[1].status").value("APPROVED"));
    }

    @Test
    void aChangeMadeFromAStaleViewIsRefusedInsteadOfOverwritingSomeoneElsesWork() throws Exception {
        deliver(SamplePages.roof());
        String item = "/api/extraction/takeoffs/" + ROOF + "/items/" + itemId(ROOF, "R-1");
        long seen = items.findById(itemId(ROOF, "R-1")).orElseThrow().getVersion();
        long takeoffSeen = takeoffs.findById(ROOF).orElseThrow().getVersion();

        // Another reviewer changes the item first.
        mvc.perform(send(patch(item), "{\"finish\": \"PVDF Zinc Grey\", \"expectedVersion\": " + seen + "}")).andExpect(status().isOk());

        // This reviewer still has the old version on screen.
        mvc.perform(send(patch(item), "{\"quantity\": 1, \"expectedVersion\": " + seen + "}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("changed by someone else")));
        mvc.perform(send(post(item + "/approve"), "{\"expectedVersion\": " + seen + "}")).andExpect(status().isConflict());
        mvc.perform(send(post(item + "/reject"), "{\"expectedVersion\": " + seen + "}")).andExpect(status().isConflict());
        mvc.perform(send(post("/api/extraction/takeoffs/" + ROOF + "/approve"), "{\"expectedVersion\": " + takeoffSeen + "}"))
                .andExpect(status().isConflict());
        assertThat(items.findById(itemId(ROOF, "R-1")).orElseThrow().getQuantity()).isEqualTo(12450.0);

        // After reloading, the same change goes through.
        long current = items.findById(itemId(ROOF, "R-1")).orElseThrow().getVersion();
        assertThat(current).isGreaterThan(seen);
        mvc.perform(send(post(item + "/approve"), "{\"expectedVersion\": " + current + "}")).andExpect(status().isOk());
        mvc.perform(get("/api/extraction/takeoffs/" + ROOF).with(estimator()))
                .andExpect(jsonPath("$.version").isNumber()).andExpect(jsonPath("$.items[0].version").isNumber());
    }

    @Test
    void aTakeoffCannotBeApprovedWhileItemsAreUndecided() throws Exception {
        deliver(SamplePages.roof());

        mvc.perform(post("/api/extraction/takeoffs/" + ROOF + "/approve").with(estimator()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("5 item(s) still need a decision"));
        assertThat(outbox.count()).isZero();
    }

    @Test
    void approvingATakeoffAnnouncesItsBaseBidLinesOnceAndLocksIt() throws Exception {
        deliver(SamplePages.roof());
        String base = "/api/extraction/takeoffs/" + ROOF;
        for (String ref : List.of("R-1", "R-2", "R-3", "ALT-2")) {
            mvc.perform(post(base + "/items/" + itemId(ROOF, ref) + "/approve").with(estimator())).andExpect(status().isOk());
        }
        mvc.perform(send(post(base + "/items/" + itemId(ROOF, "F-1") + "/reject"), "{\"note\": \"by the roofing sub\"}"))
                .andExpect(status().isOk());

        mvc.perform(post(base + "/approve").with(estimator()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("APPROVED"));

        assertThat(outbox.count()).isEqualTo(1);
        OutboxEvent event = outbox.findAll().get(0);
        assertThat(event.getType()).isEqualTo(Events.TAKEOFF_APPROVED);
        TakeoffApprovedPayload payload = json.read(event.getPayload().getBytes(StandardCharsets.UTF_8), TakeoffApprovedPayload.class);
        assertThat(payload.documentId()).isEqualTo(ROOF);
        assertThat(payload.projectName()).isEqualTo("spec-07-41-13-roof-panels");
        assertThat(payload.approvedBy()).isEqualTo("estimator");
        // The rejected line and the alternate (not in the base bid) are left out.
        assertThat(payload.lines()).extracting(TakeoffApprovedPayload.Line::quantity).containsExactly(12450.0, 310.0, 640.0);
        assertThat(payload.lines()).extracting(TakeoffApprovedPayload.Line::lineNo).containsExactly(1, 2, 3);
        assertThat(payload.lines().get(0).unit()).isEqualTo("SF");
        assertThat(payload.lines().get(0).memo()).startsWith("R-1 | galvalume steel | 24 ga");

        // Approved is final: no second announcement, no more edits, no re-extraction.
        mvc.perform(post(base + "/approve").with(estimator())).andExpect(status().isConflict());
        mvc.perform(send(patch(base + "/items/" + itemId(ROOF, "R-1")), "{\"quantity\": 1}")).andExpect(status().isConflict());
        mvc.perform(post(base + "/extract").with(estimator())).andExpect(status().isConflict());
        assertThat(outbox.count()).isEqualTo(1);
    }

    @Test
    void anUnknownTakeoffIsNotFoundAndEveryRouteNeedsTheEstimatorRole() throws Exception {
        mvc.perform(get("/api/extraction/takeoffs/doc_nope").with(estimator())).andExpect(status().isNotFound());
        mvc.perform(get("/api/extraction/takeoffs/" + ROOF)).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/extraction/takeoffs/" + ROOF + "/approve")
                .with(jwt().authorities(new SimpleGrantedAuthority("ROLE_viewer")))).andExpect(status().isForbidden());
    }
}
