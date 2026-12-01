package com.bidtakeoff.search.keyword;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.bidtakeoff.search.passage.Chunker;
import com.bidtakeoff.search.passage.Passage;
import com.bidtakeoff.search.support.SamplePages;

class KeywordSearchTest {

    private static final List<Passage> PASSAGES = new ArrayList<>();

    static {
        PASSAGES.addAll(Chunker.chunk("roof", "roof.pdf", SamplePages.pages(SamplePages.ROOF_SHA)));
        PASSAGES.addAll(Chunker.chunk("scan", "scan.pdf", SamplePages.pages(SamplePages.SCAN_SHA)));
    }

    private static Passage top(String query) {
        return PASSAGES.get(KeywordSearch.rank(PASSAGES, query, 5).get(0).index());
    }

    @Test
    void dropsWordsThatCarryNoMeaning() {
        assertThat(KeywordSearch.queryTerms("How long is the finish warranty?")).containsExactly("long", "finish", "warranty");
    }

    @Test
    void findsTheParagraphThatAnswersAQuestion() {
        assertThat(top("How long is the finish warranty?").text()).startsWith("1.4 WARRANTY");
        assertThat(top("snow guard alternate base bid").text()).contains("Alternate No. 2");
    }

    @Test
    void findsAScheduleRowByItsWords() {
        KeywordSearch.Ranked best = KeywordSearch.rank(PASSAGES, "ridge cap", 5).get(0);

        assertThat(PASSAGES.get(best.index()).text()).startsWith("R-2");
        assertThat(best.matched()).containsExactly("ridge", "cap");
        assertThat(best.score()).isPositive();
    }

    @Test
    void stillMatchesAWordThatOcrDamaged() {
        // The scan reads "foamed" as "toamed".
        assertThat(top("foamed insulation core").text()).startsWith("2.1 INSULATED METAL WALL PANELS");
    }

    @Test
    void acceptsTradeAbbreviationsButNotTwoLetterOnes() {
        assertThat(KeywordSearch.prefixMatches("galv", "galvanized")).isTrue();
        assertThat(KeywordSearch.prefixMatches("galvanized", "galv")).isTrue();
        assertThat(KeywordSearch.prefixMatches("ga", "galvanized")).isFalse();
        assertThat(KeywordSearch.prefixMatches("24", "240")).isFalse();
        assertThat(KeywordSearch.rank(PASSAGES, "galv steel faces", 5)).isNotEmpty();
    }

    @Test
    void cannotFindAParaphraseWhichIsWhatVectorSearchIsFor() {
        List<KeywordSearch.Ranked> ranked = KeywordSearch.rank(PASSAGES, "guarantee", 5);

        assertThat(ranked).noneMatch(r -> PASSAGES.get(r.index()).text().startsWith("1.4 WARRANTY"));
    }

    @Test
    void returnsNothingForAQueryOfStopwordsOrNoPassages() {
        assertThat(KeywordSearch.rank(PASSAGES, "what is the", 5)).isEmpty();
        assertThat(KeywordSearch.rank(List.of(), "warranty", 5)).isEmpty();
    }

    @Test
    void ordersByScoreAndRespectsTheLimit() {
        List<KeywordSearch.Ranked> ranked = KeywordSearch.rank(PASSAGES, "galvalume steel panels", 3);

        assertThat(ranked).hasSize(3);
        assertThat(ranked.get(0).score()).isGreaterThanOrEqualTo(ranked.get(1).score());
        assertThat(ranked.get(1).score()).isGreaterThanOrEqualTo(ranked.get(2).score());
    }
}
