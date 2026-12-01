package com.bidtakeoff.ingestion.document;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.amqp.AmqpConnectException;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.AmqpException;
import org.springframework.amqp.rabbit.core.RabbitOperations;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import com.bidtakeoff.common.trace.RequestIdFilter;
import com.bidtakeoff.messaging.EventHousekeeping;
import com.bidtakeoff.messaging.OutboxEvent;
import com.bidtakeoff.messaging.OutboxPublisher;
import com.bidtakeoff.messaging.OutboxRepository;
import com.bidtakeoff.messaging.ProcessedEvent;
import com.bidtakeoff.messaging.ProcessedEventRepository;
import com.bidtakeoff.ingestion.pdf.PageText;
import com.bidtakeoff.ingestion.pdf.PdfReader;
import com.bidtakeoff.ingestion.support.IntegrationTest;
import com.jayway.jsonpath.JsonPath;

/**
 * Upload to announcement, against a real Postgres. The PDF tools and the broker are replaced, so
 * these tests are about what the service does with their results, including when they fail.
 */
@IntegrationTest
class DocumentFlowTest {

    private static final String URL = "/api/ingestion/documents";

    private static RequestPostProcessor estimator() {
        return jwt().jwt(token -> token.subject("sam")).authorities(new SimpleGrantedAuthority("ROLE_estimator"));
    }

    @Autowired
    WebApplicationContext context;
    @Autowired
    DocumentRepository documents;
    @Autowired
    DocumentPageRepository pages;
    @Autowired
    OutboxRepository outbox;
    @Autowired
    OutboxPublisher publisher;

    @MockitoBean
    RabbitTemplate rabbit;
    @Autowired
    DocumentService service;
    @Autowired
    EventHousekeeping housekeeping;
    @Autowired
    ProcessedEventRepository processed;

    @MockitoBean
    PdfReader reader;

    MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).addFilters(new RequestIdFilter()).apply(springSecurity()).build();
        outbox.deleteAll();
        pages.deleteAll();
        documents.deleteAll();
        // The publisher sends a batch inside invoke() and waits for confirms; run it on the mock.
        when(rabbit.invoke(any())).thenAnswer(call -> call.<RabbitOperations.OperationsCallback<?>>getArgument(0).doInRabbit(rabbit));
        when(reader.readPages(any(Path.class))).thenReturn(List.of(
                PageText.fromTextLayer(1, "SECTION 07 41 13 - METAL ROOF PANELS"),
                new PageText(2, "R-1 Standing seam roof panels 12,450 SF", PageText.Method.OCR, 91.2, 66.0)));
    }

    private static MockMultipartFile pdf(String name, String body) {
        return new MockMultipartFile("file", name, "application/pdf", ("%PDF-1.7 " + body).getBytes(StandardCharsets.UTF_8));
    }

    private String upload(MockMultipartFile file) throws Exception {
        String json = mvc.perform(multipart(URL).file(file).with(estimator()))
                .andExpect(status().isAccepted())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(json, "$.id");
    }

    private void awaitStatus(String id, DocumentStatus expected) {
        await().atMost(Duration.ofSeconds(15))
                .untilAsserted(() -> assertThat(documents.findById(id).orElseThrow().getStatus()).isEqualTo(expected));
    }

    @Test
    void anUploadIsAcceptedThenReadInTheBackgroundAndItsPagesCanBeFetched() throws Exception {
        String id = upload(pdf("roof.pdf", "accepted"));
        awaitStatus(id, DocumentStatus.READY);

        mvc.perform(get(URL + "/" + id).with(estimator()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.filename").value("roof.pdf"))
                .andExpect(jsonPath("$.uploadedBy").value("sam"))
                .andExpect(jsonPath("$.status").value("READY"))
                .andExpect(jsonPath("$.pages.length()").value(2))
                .andExpect(jsonPath("$.pages[0].method").value("TEXT"))
                .andExpect(jsonPath("$.pages[1].ocrConfidence").value(91.2))
                .andExpect(jsonPath("$.pages[1].text").value("R-1 Standing seam roof panels 12,450 SF"));
        mvc.perform(get(URL).with(estimator()))
                .andExpect(jsonPath("$[0].id").value(id))
                .andExpect(jsonPath("$[0].pageCount").value(2));
    }

    @Test
    void aReadDocumentIsAnnouncedOnceWithItsPageTextAndTheEventIdForDeDuplication() throws Exception {
        String id = upload(pdf("roof.pdf", "announced"));
        awaitStatus(id, DocumentStatus.READY);
        OutboxEvent event = outbox.findAll().get(0);
        assertThat(event.getPublishedAt()).isNull();

        assertThat(publisher.publishBatch()).isEqualTo(1);

        ArgumentCaptor<Message> sent = ArgumentCaptor.forClass(Message.class);
        verify(rabbit).send(eq("bta.events"), eq("document.ingested"), sent.capture());
        assertThat(sent.getValue().getMessageProperties().getMessageId()).isEqualTo(event.getId().toString());
        assertThat(sent.getValue().getMessageProperties().getContentType()).isEqualTo("application/json");
        String body = new String(sent.getValue().getBody(), StandardCharsets.UTF_8);
        assertThat(body).contains("\"documentId\":\"" + id + "\"").contains("12,450 SF").contains("\"method\":\"OCR\"");

        // Nothing left to send: a second tick must not repeat the message.
        assertThat(publisher.publishBatch()).isZero();
        verify(rabbit, times(1)).send(anyString(), anyString(), any(Message.class));
        assertThat(outbox.countByPublishedAtIsNull()).isZero();
    }

    @Test
    void whenTheBrokerIsDownTheEventStaysInTheOutboxAndGoesOutOnALaterTick() throws Exception {
        String id = upload(pdf("roof.pdf", "broker down"));
        awaitStatus(id, DocumentStatus.READY);
        doThrow(new AmqpConnectException(new RuntimeException("connection refused")))
                .when(rabbit).send(anyString(), anyString(), any(Message.class));

        assertThatThrownBy(() -> publisher.publishBatch()).isInstanceOf(AmqpConnectException.class);
        assertThat(outbox.countByPublishedAtIsNull()).isEqualTo(1);

        doNothing().when(rabbit).send(anyString(), anyString(), any(Message.class));
        assertThat(publisher.publishBatch()).isEqualTo(1);
        assertThat(outbox.countByPublishedAtIsNull()).isZero();
    }

    @Test
    void anEventTheBrokerDidNotConfirmIsNotMarkedSentAndGoesOutAgain() throws Exception {
        String id = upload(pdf("roof.pdf", "no confirm"));
        awaitStatus(id, DocumentStatus.READY);
        // The socket took the message, but the broker never confirmed it.
        doThrow(new AmqpException("confirms timed out") { }).when(rabbit).waitForConfirmsOrDie(anyLong());

        assertThatThrownBy(() -> publisher.publishBatch()).isInstanceOf(AmqpException.class);
        assertThat(outbox.countByPublishedAtIsNull()).isEqualTo(1);

        doNothing().when(rabbit).waitForConfirmsOrDie(anyLong());
        assertThat(publisher.publishBatch()).isEqualTo(1);
        verify(rabbit, times(2)).send(anyString(), anyString(), any(Message.class));
        assertThat(outbox.countByPublishedAtIsNull()).isZero();
    }

    @Test
    void housekeepingRemovesOldPublishedEventsButNeverOneStillOwedToTheBroker() {
        Instant longAgo = Instant.now().minus(Duration.ofDays(40));
        OutboxEvent sent = new OutboxEvent("document.ingested", "{}", longAgo);
        sent.markPublished(longAgo);
        OutboxEvent owed = new OutboxEvent("document.ingested", "{}", longAgo);
        OutboxEvent recent = new OutboxEvent("document.ingested", "{}", Instant.now());
        recent.markPublished(Instant.now());
        outbox.saveAll(List.of(sent, owed, recent));
        processed.saveAll(List.of(new ProcessedEvent(UUID.randomUUID(), longAgo), new ProcessedEvent(UUID.randomUUID(), Instant.now())));

        assertThat(housekeeping.prune()).isEqualTo(2);

        assertThat(outbox.findAll()).extracting(OutboxEvent::getId).containsExactlyInAnyOrder(owed.getId(), recent.getId());
        assertThat(processed.count()).isEqualTo(1);
        processed.deleteAll();
    }

    @Test
    void theRequestIdFollowsTheUploadOntoItsBackgroundThreadAndIntoTheEvent() throws Exception {
        String json = mvc.perform(multipart(URL).file(pdf("roof.pdf", "traced")).header("X-Request-Id", "req-123").with(estimator()))
                .andExpect(status().isAccepted())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.header().string("X-Request-Id", "req-123"))
                .andReturn().getResponse().getContentAsString();
        String id = JsonPath.read(json, "$.id");
        awaitStatus(id, DocumentStatus.READY);

        // The event was written by the background reader, not by the request thread.
        assertThat(outbox.findAll().get(0).getCorrelationId()).isEqualTo("req-123");

        publisher.publishBatch();
        ArgumentCaptor<Message> sent = ArgumentCaptor.forClass(Message.class);
        verify(rabbit).send(anyString(), anyString(), sent.capture());
        assertThat(sent.getValue().getMessageProperties().getHeaders()).containsEntry("X-Request-Id", "req-123");
    }

    @Test
    void uploadingAFailedFileAgainTriesAgain() throws Exception {
        when(reader.readPages(any(Path.class))).thenThrow(new IllegalStateException("tesseract did not finish within 120s and was stopped"));
        String id = upload(pdf("roof.pdf", "retry me"));
        awaitStatus(id, DocumentStatus.FAILED);

        doReturn(List.of(PageText.fromTextLayer(1, "SECTION 07 41 13"))).when(reader).readPages(any(Path.class));
        assertThat(upload(pdf("roof.pdf", "retry me"))).isEqualTo(id);

        awaitStatus(id, DocumentStatus.READY);
        assertThat(documents.findById(id).orElseThrow().getError()).isNull();
        assertThat(outbox.count()).isEqualTo(1);
    }

    @Test
    void aDocumentOrphanedByARestartIsReadAgainAndAFreshOneIsLeftAlone() {
        // Still INGESTING two hours after it started: whatever was reading it is gone.
        Instant twoHoursAgo = Instant.now().minus(Duration.ofHours(2));
        documents.save(new Document("doc_orphan", "orphan.pdf", "a".repeat(64), twoHoursAgo, "sam"));
        documents.save(new Document("doc_fresh", "fresh.pdf", "b".repeat(64), Instant.now(), "sam"));

        assertThat(service.recoverStale()).isEqualTo(1);

        awaitStatus("doc_orphan", DocumentStatus.READY);
        assertThat(documents.findById("doc_fresh").orElseThrow().getStatus()).isEqualTo(DocumentStatus.INGESTING);
        // Taken once: a second sweep, or a second instance, finds nothing to do.
        assertThat(service.recoverStale()).isZero();
        verify(reader, times(1)).readPages(any(Path.class));
    }

    @Test
    void uploadingTheSameFileAgainReturnsTheSameDocumentAndDoesNoNewWork() throws Exception {
        String first = upload(pdf("roof.pdf", "same bytes"));
        awaitStatus(first, DocumentStatus.READY);

        String second = upload(pdf("renamed-copy.pdf", "same bytes"));

        assertThat(second).isEqualTo(first);
        verify(reader, times(1)).readPages(any(Path.class));
        assertThat(documents.count()).isEqualTo(1);
        assertThat(outbox.count()).isEqualTo(1);
    }

    @Test
    void aFileThatCannotBeReadIsMarkedFailedWithTheReasonAndIsNotAnnounced() throws Exception {
        when(reader.readPages(any(Path.class))).thenThrow(new IllegalStateException("pdfinfo failed (1): Syntax Error"));

        String id = upload(pdf("broken.pdf", "cannot be read"));
        awaitStatus(id, DocumentStatus.FAILED);

        mvc.perform(get(URL + "/" + id).with(estimator()))
                .andExpect(jsonPath("$.status").value("FAILED"))
                .andExpect(jsonPath("$.error").value("pdfinfo failed (1): Syntax Error"))
                .andExpect(jsonPath("$.pages.length()").value(0));
        assertThat(outbox.count()).isZero();
    }

    @Test
    void rejectsAFileThatIsNotAPdfByItsBytesWhateverItIsCalled() throws Exception {
        MockMultipartFile disguised = new MockMultipartFile("file", "spec.pdf", "application/pdf", "PK zip bytes".getBytes());

        mvc.perform(multipart(URL).file(disguised).with(estimator()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Only PDF files are supported"));
        mvc.perform(multipart(URL).file(new MockMultipartFile("file", "empty.pdf", "application/pdf", new byte[0])).with(estimator()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("The file is empty"));
        verify(reader, never()).readPages(any(Path.class));
    }

    @Test
    void keepsOnlyTheFileNameFromWhateverPathTheClientSends() throws Exception {
        String id = upload(pdf("../../etc/passwd.pdf", "path traversal"));

        assertThat(documents.findById(id).orElseThrow().getFilename()).isEqualTo("passwd.pdf");
    }

    @Test
    void uploadingNeedsTheEstimatorRole() throws Exception {
        mvc.perform(multipart(URL).file(pdf("roof.pdf", "no token"))).andExpect(status().isUnauthorized());
        mvc.perform(multipart(URL).file(pdf("roof.pdf", "viewer")).with(jwt().authorities(new SimpleGrantedAuthority("ROLE_viewer"))))
                .andExpect(status().isForbidden());
        assertThat(documents.count()).isZero();
    }

    @Test
    void anUnknownDocumentIsA404WithAReason() throws Exception {
        mvc.perform(get(URL + "/doc_missing").with(estimator()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail").value("Document doc_missing not found"));
        mvc.perform(get(URL + "/doc_missing/pages/1/image").with(estimator())).andExpect(status().isNotFound());
    }
}
