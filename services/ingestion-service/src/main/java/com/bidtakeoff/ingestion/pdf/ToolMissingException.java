package com.bidtakeoff.ingestion.pdf;

/** poppler-utils or tesseract-ocr is not installed where this service runs. */
public class ToolMissingException extends RuntimeException {

    public ToolMissingException(String command) {
        super('"' + command + "\" is not installed. Install poppler-utils and tesseract-ocr, or run the stack with docker compose.");
    }
}
