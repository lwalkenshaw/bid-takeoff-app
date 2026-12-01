package com.bidtakeoff.search.passage;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.bidtakeoff.messaging.DocumentIngestedPayload.Page;

/**
 * Splits pages into passages at spec headings ("SECTION 07 41 13", "PART 2", "2.4 ALTERNATES")
 * and at schedule rows ("R-1 ..."). Splitting on the document's own structure, not on a fixed
 * number of characters, keeps each rule and each schedule row whole, which is what gets cited.
 */
public final class Chunker {

    private static final Pattern SECTION_NUMBER = Pattern.compile("\\b(\\d{2})\\s?(\\d{2})\\s?(\\d{2})\\b");
    // Case-sensitive on purpose: "SECTION 07 41 13" starts a section, but prose such as
    // "Section 06 10 00 Rough Carpentry." under RELATED SECTIONS only mentions one.
    private static final Pattern SECTION_HEADING = Pattern.compile("^\\s*SECTION\\s+\\d{2}\\s?\\d{2}\\s?\\d{2}\\b");
    // R-1, ALT-2, F-1, and what OCR makes of them: "Ww-1", "E1".
    private static final Pattern SCHEDULE_ROW = Pattern.compile("^\\s*[A-Z]{1,3}[a-z]?[-.]{0,2}\\d{1,2}[A-Z]?\\s");
    private static final List<Pattern> STARTS_PASSAGE = List.of(
            SECTION_HEADING,
            Pattern.compile("^\\s*PART\\s+\\d\\b"), // PART 2 - PRODUCTS
            Pattern.compile("^\\s*\\d{1,2}\\.?\\d{1,2}\\s+[A-Z][A-Z ]{2,}"), // 2.4 ALTERNATES (OCR may drop the dot)
            Pattern.compile("^\\s*[A-Z][A-Z0-9 ,:&-]{8,}$"), // any all-caps line: titles, "BID QUANTITY SCHEDULE"
            Pattern.compile("^\\s*Item\\s{2,}Section\\b", Pattern.CASE_INSENSITIVE), // schedule header row
            SCHEDULE_ROW);

    private Chunker() {
    }

    private record Line(int start, String text) {
    }

    private static final class Open {
        final int start;
        int end;
        final String section;

        Open(int start, int end, String section) {
            this.start = start;
            this.end = end;
            this.section = section;
        }
    }

    public static List<Passage> chunk(String documentId, String filename, List<Page> pages) {
        List<Passage> passages = new ArrayList<>();
        String section = null;

        for (Page page : pages) {
            String pageText = page.text() == null ? "" : page.text();
            List<Line> lines = new ArrayList<>();
            int offset = 0;
            for (String text : pageText.split("\n", -1)) {
                lines.add(new Line(offset, text));
                offset += text.length() + 1;
            }

            Open current = null;
            for (Line line : lines) {
                if (line.text().isBlank()) {
                    continue;
                }
                int lineEnd = line.start() + line.text().length();
                if (STARTS_PASSAGE.stream().anyMatch(pattern -> pattern.matcher(line.text()).find())) {
                    flush(current, documentId, filename, page.page(), pageText, passages);
                    if (SECTION_HEADING.matcher(line.text()).find()) {
                        String named = sectionNumber(line.text());
                        if (named != null) {
                            section = named;
                        }
                    }
                    // A schedule row names its own section ("F-1  07 62 00 ..."); prefer that over the page's.
                    String rowSection = SCHEDULE_ROW.matcher(line.text()).find() ? sectionNumber(line.text()) : null;
                    current = new Open(line.start(), lineEnd, rowSection != null ? rowSection : section);
                } else if (current != null) {
                    current.end = lineEnd; // continuation line, such as a wrapped cell
                } else {
                    current = new Open(line.start(), lineEnd, section);
                }
            }
            flush(current, documentId, filename, page.page(), pageText, passages);
        }
        return passages;
    }

    private static void flush(Open open, String documentId, String filename, int page, String pageText, List<Passage> out) {
        if (open == null) {
            return;
        }
        String raw = pageText.substring(open.start, open.end);
        int lead = raw.length() - raw.stripLeading().length();
        String text = raw.strip();
        if (text.isEmpty()) {
            return;
        }
        String firstLine = text.split("\n", 2)[0].replaceAll("\\s+", " ");
        String heading = firstLine.length() > 80 ? firstLine.substring(0, 80) : firstLine;
        int start = open.start + lead;
        out.add(new Passage(Passage.id(documentId, page, start), documentId, filename, page, open.section, heading, text,
                start, start + text.length()));
    }

    private static String sectionNumber(String line) {
        Matcher matcher = SECTION_NUMBER.matcher(line);
        return matcher.find() ? matcher.group(1) + " " + matcher.group(2) + " " + matcher.group(3) : null;
    }
}
