package com.bidtakeoff.ingestion.pdf;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.bidtakeoff.ingestion.IngestionProperties;

/**
 * Against the real poppler and tesseract binaries and the sample PDFs. Skipped where the tools
 * are not installed; CI installs them, so these always run there.
 */
class PdfReaderToolsTest {

    private static final Path SAMPLES = Path.of("..", "..", "samples");

    private final CommandRunner commands = new CommandRunner();
    private final PdfReader reader = new PdfReader(commands, new IngestionProperties(Path.of("target", "test-data"), 40, java.time.Duration.ofMinutes(30)));

    @BeforeAll
    static void toolsMustBeInstalled() {
        assumeTrue(installed("pdftotext") && installed("tesseract"), "poppler-utils and tesseract-ocr are not installed");
    }

    private static boolean installed(String command) {
        try {
            new CommandRunner().run(List.of(command, "-v"));
            return true;
        } catch (ToolMissingException e) {
            return false;
        } catch (IllegalStateException e) {
            return true; // it ran, even if "-v" is not a flag it likes
        }
    }

    @Test
    void usesTheTextLayerOfAVectorPdf() {
        List<PageText> pages = reader.readPages(SAMPLES.resolve("spec-07-41-13-roof-panels.pdf"));

        assertThat(pages).hasSize(3);
        assertThat(pages).allSatisfy(page -> {
            assertThat(page.method()).isEqualTo(PageText.Method.TEXT);
            assertThat(page.ocrConfidence()).isNull();
        });
        assertThat(pages.get(2).text()).contains("12,450");
    }

    @Test
    void fallsBackToOcrForAnImageOnlyScanAndCleaningBeatsTheRawScan() {
        List<PageText> pages = reader.readPages(SAMPLES.resolve("scan-07-42-13-wall-panels.pdf"));

        assertThat(pages).hasSize(1);
        PageText page = pages.get(0);
        assertThat(page.method()).isEqualTo(PageText.Method.OCR);
        assertThat(page.text()).contains("METAL WALL PANELS");
        assertThat(page.ocrConfidence()).isGreaterThan(page.rawOcrConfidence());
    }

    @Test
    void rendersAPageImageOnceAndServesItFromTheCacheAfterThat(@TempDir Path cache) throws Exception {
        Path pdf = SAMPLES.resolve("spec-07-41-13-roof-panels.pdf");

        Path first = reader.renderPage(pdf, "doc_test", 2, cache);
        long writtenAt = Files.getLastModifiedTime(first).toMillis();
        Path second = reader.renderPage(pdf, "doc_test", 2, cache);

        assertThat(Files.size(first)).isGreaterThan(1000);
        assertThat(second).isEqualTo(first);
        assertThat(Files.getLastModifiedTime(second).toMillis()).isEqualTo(writtenAt);
    }

    @Test
    void aFileThatIsNotAPdfFailsWithAReason(@TempDir Path dir) throws Exception {
        Path fake = Files.writeString(dir.resolve("notes.pdf"), "just some text");

        assertThatThrownBy(() -> reader.readPages(fake)).isInstanceOf(IllegalStateException.class).hasMessageContaining("pdfinfo");
    }
}
