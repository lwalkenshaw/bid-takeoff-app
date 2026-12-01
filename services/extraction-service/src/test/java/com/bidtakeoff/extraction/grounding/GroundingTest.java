package com.bidtakeoff.extraction.grounding;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import com.bidtakeoff.extraction.grounding.Grounding.QuantityMatch;
import com.bidtakeoff.extraction.grounding.Grounding.UnitMatch;

class GroundingTest {

    private static final String LAYOUT_ROW =
            " R-2     07 41 13    Panel ridge cap                         Galvalume steel    24      PVDF Zinc Gray   310      LF";
    private static final String ROW = "R-3 07 41 13 Eave trim with continuous cleat Galvalume steel 24 PVDF Zinc Gray 640 LF";

    @Test
    void normalizeKeepsSeparatorsInsideNumbersOnly() {
        assertThat(Grounding.normalize("Qty: 12,450 SF. Thickness 0.063 in.")).isEqualTo("qty 12,450 sf thickness 0.063 in");
    }

    @Test
    void quoteSupportTreatsLayoutWhitespaceAsIrrelevant() {
        assertThat(Grounding.quoteSupport("R-2 07 41 13 Panel ridge cap Galvalume steel 24 PVDF Zinc Gray 310 LF", LAYOUT_ROW))
                .isEqualTo(1.0);
    }

    @Test
    void quoteSupportScoresAnInventedQuoteLow() {
        assertThat(Grounding.quoteSupport("Box gutters 6 in. with downspouts 280 LF", LAYOUT_ROW)).isLessThan(0.5);
    }

    @Test
    void quoteSupportToleratesOcrNoiseButDoesNotCallItExact() {
        String ocrPage = "Ww-1 07 42 13 Insulated metat wall panels. 3 in Galvanized steel 22 SMP Slate Bive 8.200 SF";
        double score = Grounding.quoteSupport("W-1 07 42 13 Insulated metal wall panels 3 in Galvanized steel 22 SMP Slate Blue 8.200 SF", ocrPage);

        assertThat(score).isGreaterThanOrEqualTo(0.7).isLessThan(1.0);
    }

    @Test
    void anEmptyQuoteHasNoSupport() {
        assertThat(Grounding.quoteSupport("  ", LAYOUT_ROW)).isZero();
    }

    @Test
    void quantityFindsFormattedNumbers() {
        assertThat(Grounding.quantityInText(12450, "Standing seam 12,450 SF", false)).isEqualTo(QuantityMatch.EXACT);
        assertThat(Grounding.quantityInText(0.063, "fascia, 0.063 in.", false)).isEqualTo(QuantityMatch.EXACT);
    }

    @Test
    void quantityNeverAcceptsANumberThatIsNotPrinted() {
        assertThat(Grounding.quantityInText(3100, "Panel ridge cap 310 LF", false)).isEqualTo(QuantityMatch.MISSING);
        assertThat(Grounding.quantityInText(400, "Matenpaneis __| A00__|", true)).isEqualTo(QuantityMatch.MISSING);
    }

    @Test
    void quantityAcceptsOcrPeriodForCommaOnlyOnScannedPagesAndSaysSo() {
        assertThat(Grounding.quantityInText(8200, "Slate Bive 8.200 SF", true)).isEqualTo(QuantityMatch.OCR_AMBIGUOUS);
        assertThat(Grounding.quantityInText(8200, "Slate Blue 8.200 SF", false)).isEqualTo(QuantityMatch.MISSING);
    }

    @Test
    void unitAcceptsTheQuantityFollowedByItsUnitAcrossTableSpacingAndPipes() {
        assertThat(Grounding.unitAfterQuantity(640, "LF", ROW, false).status()).isEqualTo(UnitMatch.Status.MATCH);
        assertThat(Grounding.unitAfterQuantity(12450, "SF", "Zinc Gray | 12,450 | SF |", false).status()).isEqualTo(UnitMatch.Status.MATCH);
        assertThat(Grounding.unitAfterQuantity(8200, "SF", "Slate Bive 8.200 SF", true).status()).isEqualTo(UnitMatch.Status.MATCH);
    }

    @Test
    void unitAcceptsTheWaysUnitsAreWrittenOut() {
        assertThat(Grounding.unitAfterQuantity(120, "LF", "provide 120 linear feet of coping", false).status()).isEqualTo(UnitMatch.Status.MATCH);
        assertThat(Grounding.unitAfterQuantity(300, "SF", "approx. 300 sq. ft. of soffit", false).status()).isEqualTo(UnitMatch.Status.MATCH);
        assertThat(Grounding.unitAfterQuantity(85, "EA", "snow guards, 85 each", false).status()).isEqualTo(UnitMatch.Status.MATCH);
        assertThat(Grounding.unitAfterQuantity(42, "SQ", "roofing, 42 squares", false).status()).isEqualTo(UnitMatch.Status.MATCH);
    }

    @Test
    void unitRejectsANumberFromAnotherColumnOfTheSameRowLikeTheGauge() {
        assertThat(Grounding.unitAfterQuantity(24, "LF", ROW, false)).isEqualTo(new UnitMatch(UnitMatch.Status.NO_UNIT, null));
    }

    @Test
    void unitReportsTheUnitTheSourceActuallyUses() {
        assertThat(Grounding.unitAfterQuantity(640, "SF", ROW, false)).isEqualTo(new UnitMatch(UnitMatch.Status.OTHER_UNIT, "LF"));
    }

    @Test
    void unitNeverReadsSquareFeetAsRoofingSquares() {
        assertThat(Grounding.unitAfterQuantity(300, "SQ", "300 sq ft", false)).isEqualTo(new UnitMatch(UnitMatch.Status.OTHER_UNIT, "SF"));
    }

    @Test
    void recognisesTheWaysSpecsSayAlternate() {
        assertThat(Grounding.mentionsAlternate("Alternate No. 2: snow guards")).isTrue();
        assertThat(Grounding.mentionsAlternate("NOT IN THE BASE BID")).isTrue();
        assertThat(Grounding.mentionsAlternate("gutters by others")).isTrue();
        assertThat(Grounding.mentionsAlternate("downspouts N.I.C.")).isTrue();
        assertThat(Grounding.mentionsAlternate("Panel ridge cap 310 LF")).isFalse();
        assertThat(Grounding.mentionsAlternate("alternating seams")).isFalse();
    }

    @Test
    void fuzzyMatchingToleratesOneSlipInAWordButNotShortTokens() {
        assertThat(Grounding.tokenMatches("panels", "panets")).isTrue();
        assertThat(Grounding.tokenMatches("22", "24")).isFalse();
        assertThat(Grounding.tokenMatches("roof", "wall")).isFalse();
    }

    @Test
    void jaccardComparesDescriptionsByTheirWords() {
        assertThat(Grounding.jaccard("Panel ridge cap", "ridge cap panel")).isEqualTo(1.0);
        assertThat(Grounding.jaccard("Panel ridge cap", "Eave trim")).isZero();
    }
}
