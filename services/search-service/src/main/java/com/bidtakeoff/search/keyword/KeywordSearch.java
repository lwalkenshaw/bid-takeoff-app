package com.bidtakeoff.search.keyword;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import com.bidtakeoff.common.text.Grounding;
import com.bidtakeoff.search.passage.Passage;

/**
 * Keyword ranking with BM25, in code, not in the database. Postgres full-text search would not
 * do the two things bid documents need: tolerate OCR slips ("toamed" still matches "foamed") and
 * accept trade abbreviations ("galv" for "galvanized").
 *
 * Known limit: it matches words, not meaning, so a paraphrase ("guarantee" for "warranty") is
 * missed. Vector search covers that, and the two rankings are merged.
 */
public final class KeywordSearch {

    private static final double K1 = 1.2;
    private static final double B = 0.75;

    /** Words that carry no meaning in a question about a spec. */
    private static final Set<String> STOPWORDS = Set.of(("a an and are as at be by do does for how in is it its many much of on or our "
            + "shall the there this to we what which with").split(" "));

    private KeywordSearch() {
    }

    /** @param index position of the passage in the list that was searched */
    public record Ranked(int index, double score, List<String> matched) {
    }

    /** Query words worth searching for. */
    public static List<String> queryTerms(String query) {
        Set<String> terms = new LinkedHashSet<>();
        for (String token : Grounding.tokens(query)) {
            if (!STOPWORDS.contains(token)) {
                terms.add(token);
            }
        }
        return List.copyOf(terms);
    }

    /**
     * Abbreviation match, in either direction: "galv" finds "galvanized", and "galvanized" finds a
     * document's "GALV.". Words only, and at least 3 letters, so "ga" stays unmatched.
     */
    public static boolean prefixMatches(String term, String token) {
        if (hasDigit(term) || hasDigit(token)) {
            return false;
        }
        return (term.length() >= 3 && token.startsWith(term)) || (token.length() >= 3 && term.startsWith(token));
    }

    /** Returns at most {@code limit} passages that match at least one query word, best first. */
    public static List<Ranked> rank(List<Passage> passages, String query, int limit) {
        List<String> terms = queryTerms(query);
        if (terms.isEmpty() || passages.isEmpty()) {
            return List.of();
        }
        List<List<String>> tokens = passages.stream().map(passage -> Grounding.tokens(passage.text())).toList();
        double averageLength = tokens.stream().mapToInt(List::size).average().orElse(1);

        double[][] frequency = new double[terms.size()][passages.size()];
        double[] idf = new double[terms.size()];
        for (int t = 0; t < terms.size(); t++) {
            int containing = 0;
            for (int p = 0; p < passages.size(); p++) {
                frequency[t][p] = termFrequency(terms.get(t), tokens.get(p));
                if (frequency[t][p] > 0) {
                    containing++;
                }
            }
            idf[t] = Math.log(1 + (passages.size() - containing + 0.5) / (containing + 0.5));
        }

        List<Ranked> ranked = new ArrayList<>();
        for (int p = 0; p < passages.size(); p++) {
            double lengthNorm = 1 - B + B * tokens.get(p).size() / averageLength;
            double score = 0;
            List<String> matched = new ArrayList<>();
            for (int t = 0; t < terms.size(); t++) {
                double f = frequency[t][p];
                if (f == 0) {
                    continue;
                }
                matched.add(terms.get(t));
                score += idf[t] * f * (K1 + 1) / (f + K1 * lengthNorm);
            }
            score = Math.round(score * 1000) / 1000.0;
            if (score > 0) {
                ranked.add(new Ranked(p, score, matched));
            }
        }
        ranked.sort(Comparator.comparingDouble(Ranked::score).reversed());
        return ranked.size() > limit ? List.copyOf(ranked.subList(0, limit)) : ranked;
    }

    /**
     * Exact hits count 1, fuzzy (OCR slip) hits 0.8, abbreviation hits 0.6, so a passage that uses
     * the exact word still ranks first.
     */
    private static double termFrequency(String term, List<String> passageTokens) {
        double frequency = 0;
        for (String token : passageTokens) {
            if (token.equals(term)) {
                frequency += 1;
            } else if (term.length() >= 4 && Grounding.tokenMatches(term, token)) {
                frequency += 0.8;
            } else if (prefixMatches(term, token)) {
                frequency += 0.6;
            }
        }
        return frequency;
    }

    private static boolean hasDigit(String text) {
        return text.chars().anyMatch(Character::isDigit);
    }
}
