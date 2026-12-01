package com.bidtakeoff.sync.support;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.CopyOnWriteArrayList;

import com.sun.net.httpserver.HttpServer;

/** A scripted accounting API on a local port: each request gets the next queued response. */
public final class StubAccounting {

    public record Reply(int status, Map<String, String> headers, String body) {
    }

    public record Received(String authorization, String idempotencyKey, String body) {
    }

    private final HttpServer server;
    private final ConcurrentLinkedDeque<Reply> replies = new ConcurrentLinkedDeque<>();
    private final List<Received> received = new CopyOnWriteArrayList<>();
    private volatile String lastRequestId;

    public StubAccounting() {
        try {
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        server.createContext("/v1/estimates", exchange -> {
            String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            received.add(new Received(exchange.getRequestHeaders().getFirst("Authorization"),
                    exchange.getRequestHeaders().getFirst("Idempotency-Key"), body));
            lastRequestId = exchange.getRequestHeaders().getFirst("X-Request-Id");
            Reply reply = replies.poll();
            if (reply == null) {
                reply = new Reply(500, Map.of(), "{\"error\":\"the test queued no reply\"}");
            }
            reply.headers().forEach((name, value) -> exchange.getResponseHeaders().add(name, value));
            byte[] bytes = reply.body().getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(reply.status(), bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.start();
    }

    public String url() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    public void reset() {
        replies.clear();
        received.clear();
    }

    public StubAccounting reply(int status, String body) {
        replies.add(new Reply(status, Map.of(), body));
        return this;
    }

    public StubAccounting reply(int status, Map<String, String> headers, String body) {
        replies.add(new Reply(status, headers, body));
        return this;
    }

    /** The X-Request-Id header of the most recent request, or null. */
    public String lastRequestId() {
        return lastRequestId;
    }

    public List<Received> received() {
        return received;
    }

    public void stop() {
        server.stop(0);
    }
}
