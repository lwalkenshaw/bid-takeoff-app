package com.bidtakeoff.ingestion.pdf;

import java.util.Arrays;

/** What Tesseract read from one image, and how sure it was on average. */
public record OcrResult(String text, double confidence) {

    /**
     * Mean word confidence from Tesseract's TSV output. Column 11 is the confidence and column 12
     * the word; rows for blocks and lines carry -1 and an empty word, so they are left out.
     */
    static double meanConfidence(String tsv) {
        return Arrays.stream(tsv.split("\n"))
                .skip(1)
                .map(line -> line.split("\t", -1))
                .filter(cols -> cols.length >= 12 && !cols[11].isBlank())
                .mapToDouble(cols -> parse(cols[10]))
                .filter(confidence -> confidence >= 0)
                .average()
                .orElse(0);
    }

    private static double parse(String value) {
        try {
            return Double.parseDouble(value.trim());
        } catch (NumberFormatException e) {
            return -1;
        }
    }
}
