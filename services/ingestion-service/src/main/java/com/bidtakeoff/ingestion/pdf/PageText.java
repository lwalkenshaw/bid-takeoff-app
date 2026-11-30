package com.bidtakeoff.ingestion.pdf;

/**
 * The text of one page and how it was obtained.
 *
 * @param ocrConfidence    mean Tesseract word confidence 0 to 100; null for a page with a text layer
 * @param rawOcrConfidence the same before denoising, kept to show what the clean-up bought
 */
public record PageText(int page, String text, Method method, Double ocrConfidence, Double rawOcrConfidence) {

    public enum Method { TEXT, OCR }

    public static PageText fromTextLayer(int page, String text) {
        return new PageText(page, text, Method.TEXT, null, null);
    }
}
