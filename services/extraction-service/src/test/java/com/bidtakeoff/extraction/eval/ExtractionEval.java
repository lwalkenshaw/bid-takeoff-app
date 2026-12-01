package com.bidtakeoff.extraction.eval;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import com.bidtakeoff.common.text.Grounding;
import com.bidtakeoff.extraction.llm.ExtractionResponse;
import com.bidtakeoff.extraction.llm.TakeoffExtractor;
import com.bidtakeoff.extraction.model.ExtractedItem;
import com.bidtakeoff.extraction.model.Flag;
import com.bidtakeoff.extraction.support.SamplePages;
import com.bidtakeoff.extraction.validate.TakeoffValidator;
import com.bidtakeoff.messaging.DocumentIngestedPayload.Page;

import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * Scores extraction against hand-checked takeoffs (the golden set). It measures two things:
 * how much the model gets right, and what happens to what it gets wrong. A wrong item that the
 * checks block costs an estimator a minute. A wrong item that nothing flags could reach
 * accounting, so the number of those ("silent errors") must be zero.
 */
public final class ExtractionEval {

    public static final double MIN_RECALL = 0.75;

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final List<GoldenCase> GOLDEN = List.of(
            golden("01-roof-panels-spec.json", SamplePages.ROOF_SHA),
            golden("02-wall-panels-scan.json", SamplePages.SCAN_SHA));

    private ExtractionEval() {
    }

    record GoldenItem(String itemRef, String specSection, String description, String material, Integer gauge,
            double quantity, String unit, boolean isAlternate) {
    }

    record GoldenCase(String name, String sha256, List<GoldenItem> expected) {
    }

    record Detail(String item, String verdict, List<String> flags) {
    }

    public record CaseResult(String name, int golden, int predicted, int rejectedBySchema, int truePositives,
            int falseAlarms, int caughtErrors, int silentErrors, List<String> missed, int fieldsRight, int fieldsTotal,
            List<Detail> details) {
    }

    public record Summary(List<CaseResult> cases, double recall, double rawPrecision, double fieldAccuracy, int caughtErrors,
            int silentErrors, int falseAlarms, boolean passed) {
    }

    public static Summary run(TakeoffExtractor extractor) {
        List<CaseResult> results = new ArrayList<>();
        for (GoldenCase golden : GOLDEN) {
            List<Page> pages = SamplePages.pages(golden.sha256());
            ExtractionResponse response = extractor.extract(golden.sha256(), pages);
            TakeoffValidator.Result validated = TakeoffValidator.validate(response.items(), pages,
                    TakeoffValidator.Options.defaults(), "eval");

            List<GoldenItem> unmatched = new ArrayList<>(golden.expected());
            List<Detail> details = new ArrayList<>();
            int truePositives = 0;
            int falseAlarms = 0;
            int caught = 0;
            int silent = 0;
            int fieldsRight = 0;
            int fieldsTotal = 0;
            for (TakeoffValidator.ValidatedItem validatedItem : validated.items()) {
                ExtractedItem item = validatedItem.item();
                String label = (item.itemRef() == null ? "?" : item.itemRef()) + " " + item.description() + " ("
                        + TakeoffValidator.number(item.quantity()) + " " + item.unit() + ")";
                List<String> flags = validatedItem.flags().stream().map(flag -> flag.code().name()).toList();
                boolean blocking = validatedItem.flags().stream().anyMatch(Flag::blocking);
                GoldenItem match = unmatched.stream().filter(expected -> matches(item, expected)).findFirst().orElse(null);
                if (match != null) {
                    unmatched.remove(match);
                    truePositives++;
                    if (blocking) {
                        falseAlarms++;
                    }
                    fieldsTotal += 3;
                    fieldsRight += (item.material().equals(match.material()) ? 1 : 0)
                            + (Objects.equals(item.gauge(), match.gauge()) ? 1 : 0)
                            + (item.isAlternate() == match.isAlternate() ? 1 : 0);
                    details.add(new Detail(label, blocking ? "correct, but flagged" : "correct", flags));
                } else if (blocking) {
                    caught++;
                    details.add(new Detail(label, "WRONG, caught by the checks", flags));
                } else {
                    silent++;
                    details.add(new Detail(label, "WRONG, NOT CAUGHT", flags));
                }
            }
            results.add(new CaseResult(golden.name(), golden.expected().size(), validated.items().size(),
                    validated.rejected().size(), truePositives, falseAlarms, caught, silent,
                    unmatched.stream().map(g -> (g.itemRef() == null ? "?" : g.itemRef()) + " " + g.description()).toList(),
                    fieldsRight, fieldsTotal, details));
        }

        int golden = results.stream().mapToInt(CaseResult::golden).sum();
        int predicted = results.stream().mapToInt(CaseResult::predicted).sum();
        int truePositives = results.stream().mapToInt(CaseResult::truePositives).sum();
        int fieldsTotal = results.stream().mapToInt(CaseResult::fieldsTotal).sum();
        int silent = results.stream().mapToInt(CaseResult::silentErrors).sum();
        double recall = golden == 0 ? 1 : (double) truePositives / golden;
        return new Summary(results, recall, predicted == 0 ? 1 : (double) truePositives / predicted,
                fieldsTotal == 0 ? 1 : (double) results.stream().mapToInt(CaseResult::fieldsRight).sum() / fieldsTotal,
                results.stream().mapToInt(CaseResult::caughtErrors).sum(), silent,
                results.stream().mapToInt(CaseResult::falseAlarms).sum(), recall >= MIN_RECALL && silent == 0);
    }

    /** An item is the expected one when section, unit and quantity are exact and the description is close. */
    private static boolean matches(ExtractedItem item, GoldenItem expected) {
        return item.specSection().equals(expected.specSection()) && item.unit().equals(expected.unit())
                && item.quantity() == expected.quantity()
                && Grounding.jaccard(item.description(), expected.description()) >= 0.4;
    }

    public static String markdown(String title, String about, Summary summary) {
        StringBuilder out = new StringBuilder();
        out.append("## ").append(title).append(": ").append(summary.passed() ? "PASS" : "FAIL").append("\n\n")
                .append(about).append("\n\n")
                .append("Recall ").append(percent(summary.recall())).append(" (min ").append(percent(MIN_RECALL))
                .append(") · raw precision ").append(percent(summary.rawPrecision()))
                .append(" · field accuracy ").append(percent(summary.fieldAccuracy())).append("  \n")
                .append("Wrong items caught by the checks: ").append(summary.caughtErrors())
                .append(" · silent errors: ").append(summary.silentErrors()).append(" (must be 0) · false alarms: ")
                .append(summary.falseAlarms()).append("\n\n");
        for (CaseResult result : summary.cases()) {
            out.append("### ").append(result.name()).append("\n\n| Item | Verdict | Flags |\n|---|---|---|\n");
            for (Detail detail : result.details()) {
                out.append("| ").append(detail.item()).append(" | ").append(detail.verdict()).append(" | ")
                        .append(detail.flags().isEmpty() ? "-" : String.join(", ", detail.flags())).append(" |\n");
            }
            if (!result.missed().isEmpty()) {
                out.append("\nMissed: ").append(String.join("; ", result.missed())).append("\n");
            }
            if (result.rejectedBySchema() > 0) {
                out.append("\nRejected by schema validation: ").append(result.rejectedBySchema()).append("\n");
            }
            out.append("\n");
        }
        return out.toString();
    }

    private static String percent(double value) {
        return Math.round(value * 100) + "%";
    }

    private static GoldenCase golden(String file, String sha256) {
        try (InputStream in = ExtractionEval.class.getResourceAsStream("/evals/golden/" + file)) {
            Map<String, Object> raw = JSON.readValue(in, new TypeReference<Map<String, Object>>() { });
            List<GoldenItem> expected = JSON.convertValue(raw.get("expected"), new TypeReference<List<GoldenItem>>() { });
            return new GoldenCase((String) raw.get("name"), sha256, expected);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
