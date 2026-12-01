package com.bidtakeoff.search.query;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import java.util.List;

import org.junit.jupiter.api.Test;

class RankFusionTest {

    @Test
    void aPassageFoundByBothRankingsBeatsOneFoundByOnlyOne() {
        List<RankFusion.Fused> fused = RankFusion.fuse(List.of(List.of("a", "b", "c"), List.of("d", "b")));

        assertThat(fused).extracting(RankFusion.Fused::id).containsExactly("b", "a", "d", "c");
        assertThat(fused.get(0).score()).isCloseTo(1.0 / 62 + 1.0 / 62, within(1e-12));
    }

    @Test
    void positionDecidesNotTheOriginalScores() {
        List<RankFusion.Fused> fused = RankFusion.fuse(List.of(List.of("first", "second"), List.of()));

        assertThat(fused.get(0).score()).isCloseTo(1.0 / 61, within(1e-12));
        assertThat(fused.get(1).score()).isCloseTo(1.0 / 62, within(1e-12));
    }

    @Test
    void noListsGiveNoResults() {
        assertThat(RankFusion.fuse(List.of())).isEmpty();
        assertThat(RankFusion.fuse(List.of(List.of(), List.of()))).isEmpty();
    }
}
