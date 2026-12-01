package com.bidtakeoff.extraction.support;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.List;
import java.util.Map;

import com.bidtakeoff.messaging.DocumentIngestedPayload;
import com.bidtakeoff.messaging.DocumentIngestedPayload.Page;

import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * The two sample documents as ingestion read them: snapshots of their page text, so tests do not
 * depend on which Tesseract version is installed.
 */
public final class SamplePages {

    public static final String ROOF_SHA = "48c79e3e2e269c1b366ce9a65e8f56bb91903b366156dc44444e57dcafbb7bc0";
    public static final String SCAN_SHA = "f4a3b1da3f1c5268d2014c9694aa34b2891e7c86c08cff463ade7100edd97c13";

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private SamplePages() {
    }

    public static List<Page> pages(String sha256) {
        String resource = "/pages/" + sha256.substring(0, 16) + ".json";
        try (InputStream in = SamplePages.class.getResourceAsStream(resource)) {
            List<Map<String, Object>> raw = JSON.readValue(in, new TypeReference<List<Map<String, Object>>>() { });
            return raw.stream().map(page -> new Page(((Number) page.get("page")).intValue(), (String) page.get("text"),
                    ((String) page.get("method")).toUpperCase(), number(page.get("ocrConfidence")),
                    number(page.get("rawOcrConfidence")))).toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public static DocumentIngestedPayload roof() {
        return new DocumentIngestedPayload("doc_48c79e3e2e", "spec-07-41-13-roof-panels.pdf", ROOF_SHA, pages(ROOF_SHA));
    }

    public static DocumentIngestedPayload scan() {
        return new DocumentIngestedPayload("doc_f4a3b1da3f", "scan-07-42-13-wall-panels.pdf", SCAN_SHA, pages(SCAN_SHA));
    }

    private static Double number(Object value) {
        return value instanceof Number n ? n.doubleValue() : null;
    }
}
