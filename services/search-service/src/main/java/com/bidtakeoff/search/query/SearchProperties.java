package com.bidtakeoff.search.query;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * @param candidatePool how many passages each ranking contributes before they are merged
 * @param minSimilarity vector matches below this cosine similarity are ignored
 */
@ConfigurationProperties("app.search")
public record SearchProperties(int candidatePool, double minSimilarity) {
}
