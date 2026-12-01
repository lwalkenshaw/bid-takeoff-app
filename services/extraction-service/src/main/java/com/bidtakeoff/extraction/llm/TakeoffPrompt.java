package com.bidtakeoff.extraction.llm;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.stream.Collectors;

import org.springframework.core.io.ClassPathResource;

import com.bidtakeoff.messaging.DocumentIngestedPayload.Page;

/** The extraction prompt. Change the rules or the schema and the version must change with them. */
public final class TakeoffPrompt {

    /**
     * Stored with every extraction and part of the recorded-fixture key, so a prompt change can
     * never be silently "tested" against responses recorded for an older prompt.
     */
    public static final String VERSION = "takeoff-extract@1";

    private static final String RULES = """
            You extract quantity takeoff line items for an architectural sheet metal contractor
            from construction bid documents (specifications, bid schedules, drawing notes).

            Rules:
            1. Only extract items where the document states an explicit quantity. Never calculate, estimate
               or infer a quantity. If a product is described but no quantity is given, do not extract it.
            2. source.quote must be copied verbatim from the page text, including the quantity and unit.
               Copy OCR mistakes exactly as they appear; do not correct them inside the quote.
            3. In the structured fields, give your best corrected reading (e.g. specSection "07 42 13" even if
               the scan reads "074213") and lower modelConfidence when the text was garbled.
            4. Use CSI MasterFormat section numbers in the form "07 41 13".
            5. Mark alternates, add-alternates, "not in base bid", "by others" and "N.I.C." items with
               isAlternate = true. Still extract them.
            6. gauge is the sheet gauge number only (e.g. 24). Use null for copper (ounce weight), aluminium
               thickness in inches or mm, or when no gauge is stated.
            7. material must be one of the allowed values; use "other" rather than guessing.
            8. modelConfidence is your honest probability that every field of the item is correct.
            9. Add short notes for anything an estimator should know (e.g. "quantities are reference only").

            Respond with ONLY a JSON object matching this JSON Schema. No prose, no markdown fences.

            """;

    private TakeoffPrompt() {
    }

    public static String system() {
        return RULES + schema();
    }

    /** Each page in its own tag, with how it was read, so the model knows which text to trust less. */
    public static String userMessage(List<Page> pages) {
        String body = pages.stream().map(page -> {
            String confidence = page.isOcr() ? " ocr_confidence=\"" + page.ocrConfidence() + "\"" : "";
            return "<page number=\"" + page.page() + "\" source=\"" + (page.isOcr() ? "ocr" : "text") + "\"" + confidence
                    + ">\n" + page.text() + "\n</page>";
        }).collect(Collectors.joining("\n\n"));
        return "Extract the takeoff line items from this bid document.\n\n" + body;
    }

    private static String schema() {
        try {
            return new ClassPathResource("prompts/takeoff-schema.json").getContentAsString(StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException("prompts/takeoff-schema.json is missing from the classpath", e);
        }
    }
}
