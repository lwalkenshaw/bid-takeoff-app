package com.bidtakeoff.search.query;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import com.bidtakeoff.search.embed.Embedder;
import com.bidtakeoff.search.keyword.KeywordSearch;
import com.bidtakeoff.search.passage.Passage;
import com.bidtakeoff.search.query.SearchViews.Hit;
import com.bidtakeoff.search.query.SearchViews.Mode;
import com.bidtakeoff.search.query.SearchViews.Result;
import com.bidtakeoff.search.query.SearchViews.Retrieval;
import com.bidtakeoff.search.store.PassageStore;
import com.bidtakeoff.search.store.PassageStore.VectorMatch;

/**
 * Hybrid retrieval: keyword (BM25) and vector search, merged by rank.
 *
 * Keyword search finds exact terms, item codes and OCR-damaged words; vector search finds
 * paraphrases. If the vector half fails for any reason, the result is the keyword list with the
 * reason attached, so search never fails because of embeddings.
 */
@Service
public class SearchService {

    private static final Logger log = LoggerFactory.getLogger(SearchService.class);

    private final PassageStore store;
    private final Optional<Embedder> embedder;
    private final SearchProperties properties;

    public SearchService(PassageStore store, Optional<Embedder> embedder, SearchProperties properties) {
        this.store = store;
        this.embedder = embedder;
        this.properties = properties;
    }

    /** @param documentId search one document, or every document when null */
    public Result search(String query, String documentId, int limit) {
        // Every passage in scope is ranked in memory. Fine for a bid package (hundreds of
        // passages); a large corpus would need an inverted index in front of this.
        List<Passage> passages = store.passages(documentId);
        List<KeywordSearch.Ranked> ranked = KeywordSearch.rank(passages, query, properties.candidatePool());
        List<String> keywordIds = ranked.stream().map(r -> passages.get(r.index()).id()).toList();

        if (embedder.isEmpty() || passages.isEmpty()) {
            return keywordOnly(passages, ranked, null, limit);
        }
        List<VectorMatch> vectorMatches;
        try {
            float[] queryVector = embedder.get().embed(List.of(query)).get(0);
            vectorMatches = store.nearest(embedder.get().model(), queryVector, documentId, properties.candidatePool())
                    .stream().filter(match -> match.similarity() >= properties.minSimilarity()).toList();
        } catch (RuntimeException e) {
            String reason = "Search by meaning is unavailable (" + e.getMessage() + "). Showing keyword matches only.";
            log.warn(reason);
            return keywordOnly(passages, ranked, reason, limit);
        }

        Map<String, Passage> byId = new LinkedHashMap<>();
        passages.forEach(passage -> byId.put(passage.id(), passage));
        List<String> vectorIds = vectorMatches.stream().map(VectorMatch::id).filter(byId::containsKey).toList();

        List<Hit> hits = new ArrayList<>();
        for (RankFusion.Fused fused : RankFusion.fuse(List.of(keywordIds, vectorIds))) {
            if (hits.size() == limit) {
                break;
            }
            int keywordIndex = keywordIds.indexOf(fused.id());
            int vectorIndex = vectorIds.indexOf(fused.id());
            Double similarity = vectorIndex < 0 ? null : round(vectorMatches.stream()
                    .filter(match -> match.id().equals(fused.id())).findFirst().orElseThrow().similarity(), 1000);
            hits.add(hit(byId.get(fused.id()), round(fused.score(), 100000),
                    keywordIndex < 0 ? List.of() : ranked.get(keywordIndex).matched(),
                    new Retrieval(keywordIndex < 0 ? null : keywordIndex + 1, vectorIndex < 0 ? null : vectorIndex + 1, similarity)));
        }
        return new Result(Mode.HYBRID, null, hits);
    }

    private static Result keywordOnly(List<Passage> passages, List<KeywordSearch.Ranked> ranked, String reason, int limit) {
        List<Hit> hits = new ArrayList<>();
        for (int i = 0; i < ranked.size() && i < limit; i++) {
            KeywordSearch.Ranked r = ranked.get(i);
            hits.add(hit(passages.get(r.index()), r.score(), r.matched(), new Retrieval(i + 1, null, null)));
        }
        return new Result(Mode.KEYWORD, reason, hits);
    }

    private static Hit hit(Passage passage, double score, List<String> matched, Retrieval retrieval) {
        return new Hit(passage.id(), passage.documentId(), passage.filename(), passage.page(), passage.section(),
                passage.heading(), passage.text(), passage.start(), passage.end(), score, matched, retrieval);
    }

    private static double round(double value, int scale) {
        return (double) Math.round(value * scale) / scale;
    }
}
