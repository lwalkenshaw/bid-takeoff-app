package com.bidtakeoff.search.embed;

import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.transformers.TransformersEmbeddingModel;

/**
 * Embeds text inside this JVM with Spring AI's ONNX runtime model (all-MiniLM-L6-v2, 384
 * dimensions). No API key and no other container: the model is downloaded once, on first use,
 * from an address pinned to a release and checked against a pinned SHA-256.
 *
 * The model is loaded on first use, not at startup, so the service starts and keyword search
 * works even where the download is not possible. After a failed load, further calls fail at once
 * for a while instead of each waiting on another download attempt.
 */
public class LocalOnnxEmbedder implements Embedder {

    public static final String MODEL = "all-MiniLM-L6-v2";
    public static final int DIMENSIONS = 384;

    private static final String BASE = "https://media.githubusercontent.com/media/spring-projects/spring-ai/v2.0.1"
            + "/models/spring-ai-transformers/src/main/resources/onnx/all-MiniLM-L6-v2/";
    private static final String TOKENIZER_BASE = "https://raw.githubusercontent.com/spring-projects/spring-ai/v2.0.1"
            + "/models/spring-ai-transformers/src/main/resources/onnx/all-MiniLM-L6-v2/";
    static final String MODEL_SHA256 = "e3dde332c13808c718680e7bf74a574e7e5d06f55bd6e1527e51509dcb8206f3";
    static final String TOKENIZER_SHA256 = "da0e79933b9ed51798a3ae27893d3c5fa4a201126cef75586296df9b4d2c62a0";
    private static final Duration RETRY_AFTER = Duration.ofSeconds(60);

    private static final Logger log = LoggerFactory.getLogger(LocalOnnxEmbedder.class);

    private final Path cacheDirectory;
    private TransformersEmbeddingModel model;
    private Instant failedAt;
    private String failure;

    public LocalOnnxEmbedder(String cacheDirectory) {
        this.cacheDirectory = Path.of(cacheDirectory);
    }

    @Override
    public String model() {
        return MODEL;
    }

    @Override
    public int dimensions() {
        return DIMENSIONS;
    }

    @Override
    public List<float[]> embed(List<String> texts) {
        return loaded().embed(texts);
    }

    private synchronized TransformersEmbeddingModel loaded() {
        if (model != null) {
            return model;
        }
        if (failedAt != null && Instant.now().isBefore(failedAt.plus(RETRY_AFTER))) {
            throw new IllegalStateException(failure);
        }
        try {
            log.info("Loading the embedding model {} (downloaded to {} on first use)", MODEL, cacheDirectory);
            Path modelFile = ModelFiles.fetch(BASE + "model.onnx", MODEL_SHA256, cacheDirectory.resolve("model.onnx"));
            Path tokenizerFile = ModelFiles.fetch(TOKENIZER_BASE + "tokenizer.json", TOKENIZER_SHA256,
                    cacheDirectory.resolve("tokenizer.json"));
            TransformersEmbeddingModel loading = new TransformersEmbeddingModel();
            loading.setModelResource(modelFile.toUri().toString());
            loading.setTokenizerResource(tokenizerFile.toUri().toString());
            loading.setResourceCacheDirectory(cacheDirectory.resolve("spring-ai").toString());
            // Pad to equal length so a batch is one tensor; cut passages longer than the model reads.
            loading.setTokenizerOptions(Map.of("padding", "true", "truncation", "true", "maxLength", "256"));
            loading.afterPropertiesSet();
            model = loading;
            failedAt = null;
            return model;
        } catch (Exception e) {
            failedAt = Instant.now();
            failure = "Could not load the embedding model: " + e.getMessage();
            throw new IllegalStateException(failure, e);
        }
    }
}
