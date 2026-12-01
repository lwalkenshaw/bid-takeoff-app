package com.bidtakeoff.sync.job;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageBuilder;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import com.bidtakeoff.messaging.ProcessedEventRepository;
import com.bidtakeoff.messaging.TakeoffApprovedPayload;
import com.bidtakeoff.sync.support.IntegrationTest;
import com.bidtakeoff.sync.support.StubAccounting;
import com.bidtakeoff.sync.webhook.WebhookSignature;

import tools.jackson.databind.json.JsonMapper;

/** From a takeoff.approved message to "posted in accounting", against a scripted accounting API. */
@IntegrationTest
class SyncFlowTest {

    private static final String DOC = "doc_48c79e3e2e";
    private static final String SECRET = "dev-webhook-secret";
    private static final String ACCEPTED = "{\"estimateId\":\"EST-00001\",\"status\":\"accepted\"}";
    private static final StubAccounting ACCOUNTING = new StubAccounting();

    @DynamicPropertySource
    static void accountingUrl(DynamicPropertyRegistry registry) {
        registry.add("app.sync.accounting-url", ACCOUNTING::url);
    }

    @AfterAll
    static void stopAccounting() {
        ACCOUNTING.stop();
    }

    @Autowired
    WebApplicationContext context;
    @Autowired
    TakeoffApprovedListener listener;
    @Autowired
    SyncService sync;
    @Autowired
    SyncJobRepository jobs;
    @Autowired
    ProcessedEventRepository processed;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    JsonMapper json;

    @MockitoBean
    RabbitTemplate rabbit;

    MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        ACCOUNTING.reset();
        jobs.deleteAll();
        processed.deleteAll();
        jdbc.update("DELETE FROM sync.webhook_event");
    }

    private static RequestPostProcessor estimator() {
        return jwt().jwt(token -> token.subject("estimator")).authorities(new SimpleGrantedAuthority("ROLE_estimator"));
    }

    private UUID approve() {
        UUID eventId = UUID.randomUUID();
        approve(eventId);
        return eventId;
    }

    private void approve(UUID eventId) {
        TakeoffApprovedPayload takeoff = new TakeoffApprovedPayload(DOC, "spec-07-41-13-roof-panels", "estimator", List.of(
                new TakeoffApprovedPayload.Line(1, "07 41 13", "Standing seam roof panels", 12450, "SF", "R-1 | galvalume steel | 24 ga"),
                new TakeoffApprovedPayload.Line(2, "07 41 13", "Panel ridge cap", 310, "LF", "R-2 | galvalume steel | 24 ga")));
        Message message = MessageBuilder.withBody(json.writeValueAsString(takeoff).getBytes(StandardCharsets.UTF_8))
                .setContentType("application/json").setMessageId(eventId.toString()).setHeader("X-Request-Id", "req-approve-1").build();
        listener.onTakeoffApproved(message);
    }

    private ResultActions job() throws Exception {
        return mvc.perform(get("/api/sync/jobs/" + DOC).with(estimator())).andExpect(status().isOk());
    }

    private ResultActions webhook(String body, String signature) throws Exception {
        var request = post("/webhooks/accounting").contentType(MediaType.APPLICATION_JSON).content(body);
        return mvc.perform(signature == null ? request : request.header(WebhookSignature.HEADER, signature));
    }

    private static String posted(String eventId) {
        return "{\"id\":\"" + eventId + "\",\"type\":\"estimate.posted\",\"createdAt\":\"2026-12-01T10:00:00Z\","
                + "\"data\":{\"estimateId\":\"EST-00001\",\"externalId\":\"" + DOC + "\"}}";
    }

    private static String signed(String body) {
        return WebhookSignature.sign(SECRET, body, Instant.now().getEpochSecond());
    }

    @Test
    @SuppressWarnings("unchecked")
    void anApprovedTakeoffIsQueuedWithItsLinesAndAStableKey() throws Exception {
        approve();

        job().andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.projectName").value("spec-07-41-13-roof-panels"))
                .andExpect(jsonPath("$.lineCount").value(2))
                .andExpect(jsonPath("$.attempts").value(0))
                .andExpect(jsonPath("$.idempotencyKey").value("takeoff-" + DOC))
                .andExpect(jsonPath("$.history[0].event").value("Queued 2 line(s), approved by estimator"));

        ACCOUNTING.reply(201, ACCEPTED);
        sync.runDue();
        Map<String, Object> sent = json.readValue(ACCOUNTING.received().get(0).body(), Map.class);
        assertThat(sent).containsEntry("externalId", DOC).containsEntry("projectName", "spec-07-41-13-roof-panels");
        assertThat((List<Map<String, Object>>) sent.get("lines")).hasSize(2).first()
                .satisfies(line -> assertThat(line).containsEntry("itemCode", "07 41 13").containsEntry("quantity", 12450.0)
                        .containsEntry("unit", "SF"));
    }

    @Test
    void theApprovalsRequestIdStaysWithTheJobAndGoesToAccountingOnALaterAttempt() throws Exception {
        approve();
        ACCOUNTING.reply(201, ACCEPTED);

        // The attempt runs on a timer thread with no request in sight; the id comes from the job.
        sync.runDue();

        job().andExpect(jsonPath("$.requestId").value("req-approve-1"));
        assertThat(ACCOUNTING.lastRequestId()).isEqualTo("req-approve-1");
        assertThat(org.slf4j.MDC.get("requestId")).isNull();
    }

    @Test
    void anOutageThenALostResponseEndInOneEstimateBecauseEveryAttemptCarriesTheSameKey() throws Exception {
        approve();
        // 503: nothing committed. 504: committed, but the answer was lost. Then the retry is recognised as a replay.
        ACCOUNTING.reply(503, "{\"error\":\"service temporarily unavailable\"}")
                .reply(504, "{\"error\":\"gateway timeout\"}")
                .reply(200, Map.of("Idempotent-Replayed", "true"), ACCEPTED);

        assertThat(sync.runDue()).isEqualTo(1);
        job().andExpect(jsonPath("$.status").value("PENDING")).andExpect(jsonPath("$.attempts").value(1))
                .andExpect(jsonPath("$.lastError").value(containsString("HTTP 503")));
        assertThat(sync.runDue()).isEqualTo(1);
        assertThat(sync.runDue()).isEqualTo(1);

        job().andExpect(jsonPath("$.status").value("ACCEPTED"))
                .andExpect(jsonPath("$.attempts").value(3))
                .andExpect(jsonPath("$.estimateId").value("EST-00001"))
                .andExpect(jsonPath("$.lastError").value(nullValue()))
                .andExpect(jsonPath("$.nextAttemptAt").value(nullValue()))
                .andExpect(jsonPath("$.history[*].event").value(hasItem(containsString("idempotent replay"))));
        assertThat(ACCOUNTING.received()).hasSize(3);
        assertThat(ACCOUNTING.received()).extracting(StubAccounting.Received::idempotencyKey).containsOnly("takeoff-" + DOC);
        assertThat(ACCOUNTING.received()).extracting(StubAccounting.Received::body).containsOnly(ACCOUNTING.received().get(0).body());
        // Accepted is not due again.
        assertThat(sync.runDue()).isZero();
    }

    @Test
    void aSignedWebhookMarksTheJobPostedAndASecondDeliveryChangesNothing() throws Exception {
        approve();
        ACCOUNTING.reply(201, ACCEPTED);
        sync.runDue();
        String body = posted("evt_1");

        webhook(body, signed(body)).andExpect(status().isOk()).andExpect(jsonPath("$.result").value("applied"));
        webhook(body, signed(body)).andExpect(status().isOk()).andExpect(jsonPath("$.result").value("duplicate"));

        job().andExpect(jsonPath("$.status").value("POSTED"))
                .andExpect(jsonPath("$.estimateId").value("EST-00001"))
                .andExpect(jsonPath("$.history.length()").value(3))
                .andExpect(jsonPath("$.history[2].event").value(containsString("confirmed by webhook evt_1")));
    }

    @Test
    void aWebhookNeedsNoTokenButIsRefusedWithoutAValidSignature() throws Exception {
        approve();
        String body = posted("evt_1");

        webhook(body, null).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.detail").value("missing signature header"));
        webhook(body, WebhookSignature.sign("wrong-secret", body, Instant.now().getEpochSecond()))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.detail").value("signature mismatch"));
        webhook(body.replace("EST-00001", "EST-99999"), signed(body)).andExpect(status().isUnauthorized());
        webhook(body, WebhookSignature.sign(SECRET, body, Instant.now().getEpochSecond() - 3600))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.detail").value("timestamp outside tolerance"));

        job().andExpect(jsonPath("$.status").value("PENDING"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM sync.webhook_event", Integer.class)).isZero();
    }

    @Test
    void aSignedWebhookThatMakesNoSenseIsABadRequestAndOneForAnUnknownDocumentIsAcknowledged() throws Exception {
        String nonsense = "{\"hello\":\"world\"}";
        webhook(nonsense, signed(nonsense)).andExpect(status().isBadRequest());

        String other = posted("evt_2").replace(DOC, "doc_unknown");
        webhook(other, signed(other)).andExpect(status().isOk()).andExpect(jsonPath("$.result").value("unknown_document"));
    }

    @Test
    void aWebhookThatOvertakesTheResponseSettlesTheJobAndNothingIsRetried() throws Exception {
        approve();
        String body = posted("evt_1");

        webhook(body, signed(body)).andExpect(status().isOk());

        job().andExpect(jsonPath("$.status").value("POSTED"));
        assertThat(sync.runDue()).isZero();
        assertThat(ACCOUNTING.received()).isEmpty();
    }

    @Test
    void aRefusedPayloadFailsAtOnceAndAPersonCanRetryIt() throws Exception {
        approve();
        ACCOUNTING.reply(422, "{\"error\":\"validation failed\"}");

        sync.runDue();

        job().andExpect(jsonPath("$.status").value("FAILED"))
                .andExpect(jsonPath("$.attempts").value(1))
                .andExpect(jsonPath("$.lastError").value(containsString("HTTP 422")));
        assertThat(sync.runDue()).isZero();

        ACCOUNTING.reply(201, ACCEPTED);
        mvc.perform(post("/api/sync/jobs/" + DOC + "/retry").with(estimator()))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.history[*].event").value(hasItem("Retry requested by estimator")));
        sync.runDue();

        job().andExpect(jsonPath("$.status").value("ACCEPTED"));
        // The manual retry reused the key: had the first attempt committed after all, this would have been a replay.
        assertThat(ACCOUNTING.received()).extracting(StubAccounting.Received::idempotencyKey).containsOnly("takeoff-" + DOC);
        mvc.perform(post("/api/sync/jobs/" + DOC + "/retry").with(estimator())).andExpect(status().isConflict());
    }

    @Test
    void givesUpAfterTheConfiguredNumberOfAttempts() throws Exception {
        approve();
        ACCOUNTING.reply(503, "{}").reply(503, "{}").reply(503, "{}");

        sync.runDue();
        sync.runDue();
        sync.runDue();

        job().andExpect(jsonPath("$.status").value("FAILED"))
                .andExpect(jsonPath("$.lastError").value(containsString("Gave up after 3 attempts")));
        assertThat(sync.runDue()).isZero();
        assertThat(ACCOUNTING.received()).hasSize(3);
    }

    @Test
    void aRateLimitIsObeyedTheNextAttemptWaitsAsLongAsAccountingAsked() throws Exception {
        approve();
        ACCOUNTING.reply(429, Map.of("Retry-After", "30"), "{\"error\":\"rate limit exceeded\"}");

        sync.runDue();

        job().andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.history[1].event").value(containsString("retrying in 30000 ms (Retry-After)")));
        assertThat(jobs.findById(DOC).orElseThrow().getNextAttemptAt()).isAfter(Instant.now().plusSeconds(20));
        assertThat(sync.runDue()).isZero();
    }

    @Test
    void theSameApprovalDeliveredTwiceQueuesOneJob() {
        UUID eventId = approve();

        approve(eventId);
        approve(); // even a second event for the same takeoff does not queue a second job

        assertThat(jobs.count()).isEqualTo(1);
    }

    @Test
    void jobsAreListedAndEveryApiRouteNeedsTheEstimatorRole() throws Exception {
        approve();

        mvc.perform(get("/api/sync/jobs").with(estimator())).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].documentId").value(DOC));
        mvc.perform(get("/api/sync/jobs/doc_nope").with(estimator())).andExpect(status().isNotFound());
        mvc.perform(get("/api/sync/jobs")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/sync/jobs/" + DOC + "/retry").with(jwt().authorities(new SimpleGrantedAuthority("ROLE_viewer"))))
                .andExpect(status().isForbidden());
    }
}
