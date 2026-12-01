package com.bidtakeoff.search.embed;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** EMBEDDINGS_MODE=local (default) embeds in-process; off leaves search keyword only. */
@Configuration
class EmbeddingConfig {

    @Bean
    @ConditionalOnProperty(name = "app.embeddings.mode", havingValue = "local", matchIfMissing = true)
    Embedder localEmbedder(@Value("${app.embeddings.cache-dir}") String cacheDirectory) {
        return new LocalOnnxEmbedder(cacheDirectory);
    }
}
