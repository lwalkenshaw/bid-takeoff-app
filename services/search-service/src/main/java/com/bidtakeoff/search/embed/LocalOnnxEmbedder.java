package com.bidtakeoff.search.embed;

import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.transformers.TransformersEmbeddingModel;

/**
 * Embeds text inside this JVM with Spring AI's ONNX runtime model (all-MiniLM-L6-v2, 384
 * dimensions). No API key and no other container: the model file is downloaded once, on first
 * use, and kept in the cache directory.
 *
 * The model is loaded on first use, not at startup, so the service starts and keyword search
 * works even where the download is not possible.
 */
public class LocalOnnxEmbedder implements Embedder {

    public static final String MODEL = "all-MiniLM-L6-v2";
    public static final int DIMENSIONS = 384;

    private static final Logger log = LoggerFactory.getLogger(LocalOnnxEmbedder.class);

    private final String cacheDirectory;
    private TransformersEmbeddingModel model;

    public LocalOnnxEmbedder(String cacheDirectory) {
        this.cacheDirectory = cacheDirectory;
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
        if (model == null) {
            log.info("Loading the embedding model {} (downloaded to {} on first use)", MODEL, cacheDirectory);
            TransformersEmbeddingModel loading = new TransformersEmbeddingModel();
            loading.setResourceCacheDirectory(cacheDirectory);
            // Pad to equal length so a batch is one tensor; cut passages longer than the model reads.
            loading.setTokenizerOptions(Map.of("padding", "true", "truncation", "true", "maxLength", "256"));
            try {
                loading.afterPropertiesSet();
            } catch (Exception e) {
                throw new IllegalStateException("Could not load the embedding model: " + e.getMessage(), e);
            }
            model = loading;
        }
        return model;
    }
}
