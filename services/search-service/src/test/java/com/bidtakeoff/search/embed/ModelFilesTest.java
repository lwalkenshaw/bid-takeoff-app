package com.bidtakeoff.search.embed;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.sun.net.httpserver.HttpServer;

class ModelFilesTest {

    private static final byte[] CONTENT = "the model weights".getBytes(StandardCharsets.UTF_8);
    // sha256 of CONTENT, computed in setUp so the test does not depend on a hand-copied constant.
    private String sha256;

    @TempDir
    Path dir;

    private HttpServer server;
    private final AtomicInteger downloads = new AtomicInteger();
    private String url;

    @BeforeEach
    void setUp() throws Exception {
        Path reference = dir.resolve("reference");
        Files.write(reference, CONTENT);
        sha256 = ModelFiles.sha256(reference);
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/model.onnx", exchange -> {
            downloads.incrementAndGet();
            exchange.sendResponseHeaders(200, CONTENT.length);
            exchange.getResponseBody().write(CONTENT);
            exchange.close();
        });
        server.createContext("/missing", exchange -> {
            exchange.sendResponseHeaders(404, -1);
            exchange.close();
        });
        server.start();
        url = "http://127.0.0.1:" + server.getAddress().getPort();
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    @Test
    void downloadsOnceAndThenUsesTheVerifiedLocalCopy() throws Exception {
        Path target = dir.resolve("cache").resolve("model.onnx");

        assertThat(ModelFiles.fetch(url + "/model.onnx", sha256, target)).isEqualTo(target);
        ModelFiles.fetch(url + "/model.onnx", sha256, target);

        assertThat(Files.readAllBytes(target)).isEqualTo(CONTENT);
        assertThat(downloads).hasValue(1);
    }

    @Test
    void refusesAFileThatIsNotTheOneExpectedAndLeavesNothingBehind() {
        Path target = dir.resolve("model.onnx");

        assertThatThrownBy(() -> ModelFiles.fetch(url + "/model.onnx", "0".repeat(64), target))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("Checksum mismatch");

        assertThat(target).doesNotExist();
        assertThat(dir.resolve("model.onnx.part")).doesNotExist();
    }

    @Test
    void replacesALocalCopyThatHasBeenChanged() throws Exception {
        Path target = dir.resolve("model.onnx");
        Files.writeString(target, "tampered");

        ModelFiles.fetch(url + "/model.onnx", sha256, target);

        assertThat(Files.readAllBytes(target)).isEqualTo(CONTENT);
        assertThat(downloads).hasValue(1);
    }

    @Test
    void reportsAFailedDownload() {
        assertThatThrownBy(() -> ModelFiles.fetch(url + "/missing", sha256, dir.resolve("model.onnx")))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("HTTP 404");
    }
}
