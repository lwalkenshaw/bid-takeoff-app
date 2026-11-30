package com.bidtakeoff.ingestion.pdf;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import org.junit.jupiter.api.Test;

class OcrResultTest {

    private static final String HEADER = "level\tpage_num\tblock_num\tpar_num\tline_num\tword_num\tleft\ttop\twidth\theight\tconf\ttext\n";

    @Test
    void averagesWordConfidencesAndIgnoresLayoutRows() {
        String tsv = HEADER
                + "1\t1\t0\t0\t0\t0\t0\t0\t2550\t3300\t-1\t\n" // page row: no word
                + "4\t1\t1\t1\t1\t0\t100\t100\t800\t40\t-1\t\n" // line row: no word
                + "5\t1\t1\t1\t1\t1\t100\t100\t200\t40\t96.5\tSECTION\n"
                + "5\t1\t1\t1\t1\t2\t320\t100\t100\t40\t80.5\t07\n";

        assertThat(OcrResult.meanConfidence(tsv)).isCloseTo(88.5, within(0.001));
    }

    @Test
    void aPageWithNoWordsHasZeroConfidence() {
        assertThat(OcrResult.meanConfidence(HEADER + "1\t1\t0\t0\t0\t0\t0\t0\t2550\t3300\t-1\t\n")).isZero();
        assertThat(OcrResult.meanConfidence("")).isZero();
    }

    @Test
    void skipsARowItCannotParseInsteadOfFailingThePage() {
        String tsv = HEADER
                + "5\t1\t1\t1\t1\t1\t100\t100\t200\t40\tnot-a-number\tgarbled\n"
                + "5\t1\t1\t1\t1\t2\t320\t100\t100\t40\t70\tPANELS\n";

        assertThat(OcrResult.meanConfidence(tsv)).isCloseTo(70, within(0.001));
    }
}
