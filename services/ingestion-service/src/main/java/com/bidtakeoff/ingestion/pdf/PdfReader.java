package com.bidtakeoff.ingestion.pdf;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import javax.imageio.ImageIO;

import org.springframework.stereotype.Component;

import com.bidtakeoff.ingestion.IngestionProperties;

/**
 * Reads a PDF page by page. A page with a real text layer is read directly; a page without one
 * is a scan, so it is rendered and put through OCR.
 */
@Component
public class PdfReader {

    private static final Pattern PAGES = Pattern.compile("^Pages:\\s+(\\d+)", Pattern.MULTILINE);

    private final CommandRunner commands;
    private final int minTextChars;

    public PdfReader(CommandRunner commands, IngestionProperties properties) {
        this.commands = commands;
        this.minTextChars = properties.minTextChars();
    }

    public int pageCount(Path pdf) {
        Matcher matcher = PAGES.matcher(commands.run(List.of("pdfinfo", pdf.toString())));
        if (!matcher.find()) {
            throw new IllegalStateException("Could not read the page count; the file may not be a valid PDF");
        }
        return Integer.parseInt(matcher.group(1));
    }

    public List<PageText> readPages(Path pdf) {
        int total = pageCount(pdf);
        Path workDir = createTempDir();
        try {
            List<PageText> pages = new ArrayList<>();
            for (int page = 1; page <= total; page++) {
                String n = String.valueOf(page);
                String text = commands.run(List.of("pdftotext", "-layout", "-f", n, "-l", n, pdf.toString(), "-"));
                if (text.replaceAll("\\s", "").length() >= minTextChars) {
                    pages.add(PageText.fromTextLayer(page, text.stripTrailing()));
                } else {
                    pages.add(ocrPage(pdf, page, workDir));
                }
            }
            return pages;
        } finally {
            deleteRecursively(workDir);
        }
    }

    /**
     * OCRs one page twice: as rendered, and after cleaning. The cleaned image usually wins, but
     * whichever Tesseract was more confident about is kept, and both scores are recorded.
     */
    private PageText ocrPage(Path pdf, int page, Path workDir) {
        Path prefix = workDir.resolve("p" + page);
        String n = String.valueOf(page);
        commands.run(List.of("pdftoppm", "-r", "300", "-gray", "-png", "-singlefile", "-f", n, "-l", n,
                pdf.toString(), prefix.toString()));
        Path rendered = Path.of(prefix + ".png");
        Path cleaned = Path.of(prefix + "-clean.png");
        try {
            BufferedImage image = ImageIO.read(rendered.toFile());
            ImageIO.write(ImageCleaner.clean(image), "png", cleaned.toFile());
        } catch (IOException e) {
            throw new UncheckedIOException("Could not clean the rendered page " + page, e);
        }
        OcrResult raw = tesseract(rendered);
        OcrResult clean = tesseract(cleaned);
        OcrResult best = clean.confidence() >= raw.confidence() ? clean : raw;
        return new PageText(page, best.text(), PageText.Method.OCR, round(best.confidence()), round(raw.confidence()));
    }

    /** Runs Tesseract once, producing both plain text and per-word confidences (TSV). */
    private OcrResult tesseract(Path image) {
        String base = image.toString().replaceFirst("\\.png$", "");
        // psm 6 = assume one uniform block of text; far better on spec tables than automatic layout.
        commands.run(List.of("tesseract", image.toString(), base, "--psm", "6", "txt", "tsv"));
        try {
            String text = Files.readString(Path.of(base + ".txt")).strip();
            return new OcrResult(text, OcrResult.meanConfidence(Files.readString(Path.of(base + ".tsv"))));
        } catch (IOException e) {
            throw new UncheckedIOException("Could not read Tesseract's output for " + image.getFileName(), e);
        }
    }

    /** Renders one page to a PNG, cached, so a reviewer can compare the text with the real page. */
    public Path renderPage(Path pdf, String cacheKey, int page, Path cacheDir) {
        int dpi = 110;
        Path prefix = cacheDir.resolve(cacheKey + "-p" + page + "-" + dpi);
        Path file = Path.of(prefix + ".png");
        if (Files.exists(file)) {
            return file;
        }
        try {
            Files.createDirectories(cacheDir);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        String n = String.valueOf(page);
        commands.run(List.of("pdftoppm", "-r", String.valueOf(dpi), "-png", "-singlefile", "-f", n, "-l", n,
                pdf.toString(), prefix.toString()));
        return file;
    }

    private static Double round(double value) {
        return Math.round(value * 10) / 10.0;
    }

    private static Path createTempDir() {
        try {
            return Files.createTempDirectory("bta-ocr-");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static void deleteRecursively(Path dir) {
        try (Stream<Path> paths = Files.walk(dir)) {
            paths.sorted(Comparator.reverseOrder()).forEach(path -> path.toFile().delete());
        } catch (IOException e) {
            // A leftover temp directory is not worth failing an ingest over.
        }
    }
}
