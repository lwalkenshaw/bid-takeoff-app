package com.bidtakeoff.extraction.grounding;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Deterministic checks that tie every extracted value back to the source text. No model is
 * involved here: this is the layer that catches hallucinations.
 */
public final class Grounding {

    private static final Pattern NUMBER = Pattern.compile("\\d[\\d.,]*\\d|\\d");
    private static final Pattern ALTERNATE = Pattern.compile(
            "\\balternate\\b|not in (the )?base bid|\\bby others\\b|\\bN\\.?I\\.?C\\.?\\b", Pattern.CASE_INSENSITIVE);
    /** Table pipes, OCR underscores, brackets and spacing that can sit between a number and its unit. */
    private static final Pattern SEPARATORS = Pattern.compile("^[\\s|_\\[\\]():;*-]+");

    /**
     * How each unit is written in specs and schedules, anchored at the text right after the number.
     * "SQ FT" must read as SF, never as SQ (roofing squares), hence the lookahead on SQ.
     */
    private static final Map<String, Pattern> UNIT_PATTERNS = Map.of(
            "SF", unit("^(s\\.?\\s?f\\.?|sq\\.?\\s?(ft|feet|foot)\\.?|square\\s+(feet|foot))(?![a-z])"),
            "LF", unit("^(l\\.?\\s?f\\.?|lin\\.?\\s?(ft|feet|foot)\\.?|linear\\s+(feet|foot)|ft\\.?|feet|foot)(?![a-z])"),
            "EA", unit("^(ea\\.?|each)(?![a-z])"),
            "SQ", unit("^(sqs?|squares?)(?!\\.?\\s?(ft|feet|foot))(?![a-z])"),
            "LS", unit("^(l\\.?\\s?s\\.?|lump\\s+sum)(?![a-z])"));
    /** Checked in this order when reporting which other unit the source uses. */
    private static final List<String> UNIT_ORDER = List.of("SF", "LF", "EA", "SQ", "LS");

    private Grounding() {
    }

    private static Pattern unit(String regex) {
        return Pattern.compile(regex, Pattern.CASE_INSENSITIVE);
    }

    /** Lower case, punctuation to spaces, and decimal points or commas kept only inside numbers. */
    public static String normalize(String text) {
        return text.toLowerCase(java.util.Locale.ROOT)
                .replaceAll("[‘’“”]", "'")
                .replaceAll("[^a-z0-9.,]+", " ")
                .replaceAll("(?<!\\d)[.,]|[.,](?!\\d)", " ")
                .replaceAll("\\s+", " ")
                .trim();
    }

    public static List<String> tokens(String text) {
        String normalized = normalize(text);
        return normalized.isEmpty() ? List.of() : List.of(normalized.split(" "));
    }

    static int levenshtein(String a, String b) {
        if (a.equals(b)) {
            return 0;
        }
        int[] prev = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) {
            prev[j] = j;
        }
        for (int i = 1; i <= a.length(); i++) {
            int diagonal = prev[0];
            prev[0] = i;
            for (int j = 1; j <= b.length(); j++) {
                int above = prev[j];
                prev[j] = Math.min(Math.min(prev[j] + 1, prev[j - 1] + 1),
                        diagonal + (a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1));
                diagonal = above;
            }
        }
        return prev[b.length()];
    }

    /** Fuzzy token equality, tolerant of OCR slips ("panels" read as "panets"). */
    public static boolean tokenMatches(String a, String b) {
        if (a.equals(b)) {
            return true;
        }
        int longest = Math.max(a.length(), b.length());
        if (longest <= 2) {
            return false;
        }
        return 1 - (double) levenshtein(a, b) / longest >= 0.75;
    }

    /**
     * How well a quote is supported by the page: 1 for an exact (normalised) match, otherwise the
     * best share of quote tokens that fuzzily match an aligned window of page tokens. The fuzzy
     * path exists for OCR'd pages.
     */
    public static double quoteSupport(String quote, String pageText) {
        List<String> q = tokens(quote);
        if (q.isEmpty()) {
            return 0;
        }
        if ((" " + normalize(pageText) + " ").contains(" " + String.join(" ", q) + " ")) {
            return 1;
        }
        List<String> page = tokens(pageText);
        double best = 0;
        int slack = Math.max(2, (int) Math.ceil(q.size() * 0.2));
        for (int start = 0; start < page.size(); start++) {
            String secondQuote = q.size() > 1 ? q.get(1) : "";
            String secondPage = start + 1 < page.size() ? page.get(start + 1) : "";
            if (!tokenMatches(q.get(0), page.get(start)) && !tokenMatches(secondQuote, secondPage)) {
                continue;
            }
            // Greedy in-order alignment within a window that allows a few inserted OCR junk tokens.
            int matched = 0;
            int position = start;
            int end = Math.min(page.size(), start + q.size() + slack);
            for (String token : q) {
                for (int k = position; k < end; k++) {
                    if (tokenMatches(token, page.get(k))) {
                        matched++;
                        position = k + 1;
                        break;
                    }
                }
            }
            best = Math.max(best, (double) matched / q.size());
            if (best == 1) {
                break;
            }
        }
        return best;
    }

    public enum QuantityMatch { EXACT, OCR_AMBIGUOUS, MISSING }

    /**
     * Checks that the claimed quantity is literally printed in the quoted text. On OCR'd pages a
     * thousands separator often comes out as "." ("8.200"), so that reading is accepted but
     * reported as ambiguous, for a person to confirm.
     */
    public static QuantityMatch quantityInText(double quantity, String text, boolean isOcr) {
        boolean ambiguous = false;
        Matcher matcher = NUMBER.matcher(text);
        while (matcher.find()) {
            String token = matcher.group();
            if (parse(token.replace(",", "")) == quantity) {
                return QuantityMatch.EXACT;
            }
            if (isOcr && parse(token.replaceAll("[.,]", "")) == quantity) {
                ambiguous = true;
            }
        }
        return ambiguous ? QuantityMatch.OCR_AMBIGUOUS : QuantityMatch.MISSING;
    }

    /** MATCH, or OTHER_UNIT with the unit the source uses, or NO_UNIT. */
    public record UnitMatch(Status status, String found) {

        public enum Status { MATCH, OTHER_UNIT, NO_UNIT }

        static final UnitMatch MATCHED = new UnitMatch(Status.MATCH, null);
        static final UnitMatch NONE = new UnitMatch(Status.NO_UNIT, null);
    }

    /**
     * Checks that the quantity in the quote is followed by the item's unit. quantityInText only
     * proves the number is printed somewhere in the quote, so without this a gauge ("24") from the
     * same table row, or 640 SF for a 640 LF line, would pass as grounded.
     */
    public static UnitMatch unitAfterQuantity(double quantity, String unit, String text, boolean isOcr) {
        String found = null;
        Matcher matcher = NUMBER.matcher(text);
        while (matcher.find()) {
            String token = matcher.group();
            boolean sameNumber = parse(token.replace(",", "")) == quantity
                    || (isOcr && parse(token.replaceAll("[.,]", "")) == quantity);
            if (!sameNumber) {
                continue;
            }
            String after = SEPARATORS.matcher(text.substring(matcher.end())).replaceFirst("");
            if (UNIT_PATTERNS.get(unit).matcher(after).find()) {
                return UnitMatch.MATCHED;
            }
            if (found == null) {
                found = UNIT_ORDER.stream().filter(u -> UNIT_PATTERNS.get(u).matcher(after).find()).findFirst().orElse(null);
            }
        }
        return found != null ? new UnitMatch(UnitMatch.Status.OTHER_UNIT, found) : UnitMatch.NONE;
    }

    public static double jaccard(String a, String b) {
        Set<String> first = new HashSet<>(tokens(a));
        Set<String> second = new HashSet<>(tokens(b));
        if (first.isEmpty() && second.isEmpty()) {
            return 1;
        }
        List<String> shared = new ArrayList<>(first);
        shared.retainAll(second);
        return (double) shared.size() / (first.size() + second.size() - shared.size());
    }

    public static boolean mentionsAlternate(String text) {
        return ALTERNATE.matcher(text).find();
    }

    /** NaN for anything that is not one number, such as "1.2.3". NaN never equals a quantity. */
    private static double parse(String number) {
        try {
            return Double.parseDouble(number);
        } catch (NumberFormatException e) {
            return Double.NaN;
        }
    }
}
