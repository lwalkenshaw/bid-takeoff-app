package com.bidtakeoff.search.passage;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.bidtakeoff.messaging.DocumentIngestedPayload.Page;
import com.bidtakeoff.search.support.SamplePages;

class ChunkerTest {

    private static final List<Page> ROOF_PAGES = SamplePages.pages(SamplePages.ROOF_SHA);
    private static final List<Passage> ROOF = Chunker.chunk("doc", "roof.pdf", ROOF_PAGES);

    private static Passage starting(List<Passage> passages, String prefix) {
        return passages.stream().filter(passage -> passage.text().startsWith(prefix)).findFirst().orElseThrow();
    }

    @Test
    void splitsAtSpecHeadingsAndKeepsWrappedLinesWithTheirParagraph() {
        Passage warranty = starting(ROOF, "1.4 WARRANTY");
        assertThat(warranty.page()).isEqualTo(1);
        assertThat(warranty.section()).isEqualTo("07 41 13");
        assertThat(warranty.text()).contains("20 year finish warranty");

        Passage alternates = starting(ROOF, "2.4 ALTERNATES");
        assertThat(alternates.page()).isEqualTo(2);
        assertThat(alternates.text()).contains("NOT IN THE BASE BID").contains("priced separately");
    }

    @Test
    void everyScheduleRowIsItsOwnPassageWithTheSectionTheRowNames() {
        assertThat(starting(ROOF, "R-2").text()).contains("Panel ridge cap").contains("310").doesNotContain("R-3");
        assertThat(starting(ROOF, "R-2").section()).isEqualTo("07 41 13");
        assertThat(starting(ROOF, "F-1").section()).isEqualTo("07 62 00");
        // The alternate's cells wrap over three lines; they stay with their row.
        assertThat(starting(ROOF, "ALT-2").text()).contains("IN BASE BID").contains("85");
        assertThat(starting(ROOF, "ALT-2").section()).isEqualTo("07 72 53");
    }

    @Test
    void aMentionOfAnotherSectionInProseDoesNotStartANewSection() {
        assertThat(starting(ROOF, "1.3 SUBMITTALS").section()).isEqualTo("07 41 13");
    }

    @Test
    void offsetsPointAtTheExactTextOnThePageSoItCanBeHighlighted() {
        assertThat(ROOF).isNotEmpty().allSatisfy(passage -> {
            String pageText = ROOF_PAGES.get(passage.page() - 1).text();
            assertThat(pageText.substring(passage.start(), passage.end())).isEqualTo(passage.text());
            assertThat(passage.id()).isEqualTo("doc:" + passage.page() + ":" + passage.start());
            assertThat(passage.heading().length()).isLessThanOrEqualTo(80);
        });
        assertThat(ROOF.stream().map(Passage::id).distinct()).hasSameSizeAs(ROOF);
    }

    @Test
    void anOcrPageIsSplitTheSameWayDespiteItsNoise() {
        List<Passage> scan = Chunker.chunk("scan", "scan.pdf", SamplePages.pages(SamplePages.SCAN_SHA));

        assertThat(starting(scan, "2.1 INSULATED METAL WALL PANELS").text()).contains("3 in. thick").contains("Slate Blue");
        // OCR dropped the dot from "2.2"; the heading is still recognised.
        assertThat(starting(scan, "22 ACM RAINSCREEN").text()).contains("4 mm");
        assertThat(starting(scan, "Ww-1").text()).contains("8.200 SF").doesNotContain("Ww.-2");
    }

    @Test
    void anEmptyDocumentHasNoPassages() {
        assertThat(Chunker.chunk("doc", "empty.pdf", List.of(new Page(1, "  \n\n ", "TEXT", null, null)))).isEmpty();
    }
}
