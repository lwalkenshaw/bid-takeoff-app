package com.bidtakeoff.ingestion.pdf;

import static org.assertj.core.api.Assertions.assertThat;

import java.awt.image.BufferedImage;

import org.junit.jupiter.api.Test;

class ImageCleanerTest {

    private static BufferedImage filled(int width, int height, int gray) {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_BYTE_GRAY);
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                image.getRaster().setSample(x, y, 0, gray);
            }
        }
        return image;
    }

    private static int at(BufferedImage image, int x, int y) {
        return image.getRaster().getSample(x, y, 0);
    }

    @Test
    void removesIsolatedSpecksFromAWhitePage() {
        BufferedImage page = filled(20, 20, 255);
        page.getRaster().setSample(10, 10, 0, 0); // pepper
        page.getRaster().setSample(3, 15, 0, 0);

        BufferedImage cleaned = ImageCleaner.clean(page);

        assertThat(at(cleaned, 10, 10)).isEqualTo(255);
        assertThat(at(cleaned, 3, 15)).isEqualTo(255);
    }

    @Test
    void keepsSolidInkSuchAsAThickStroke() {
        BufferedImage page = filled(30, 30, 255);
        for (int y = 5; y < 25; y++) {
            for (int x = 10; x < 20; x++) {
                page.getRaster().setSample(x, y, 0, 0);
            }
        }

        BufferedImage cleaned = ImageCleaner.clean(page);

        assertThat(at(cleaned, 15, 15)).isZero();
        assertThat(at(cleaned, 2, 2)).isEqualTo(255);
    }

    @Test
    void turnsGreyIntoBlackOrWhiteAtTheThreshold() {
        assertThat(at(ImageCleaner.clean(filled(8, 8, ImageCleaner.THRESHOLD - 1)), 4, 4)).isZero();
        assertThat(at(ImageCleaner.clean(filled(8, 8, ImageCleaner.THRESHOLD)), 4, 4)).isEqualTo(255);
    }

    @Test
    void acceptsAColourImageAndReturnsGreyscaleOfTheSameSize() {
        BufferedImage colour = new BufferedImage(12, 9, BufferedImage.TYPE_INT_RGB);
        colour.getGraphics().fillRect(0, 0, 12, 9); // white

        BufferedImage cleaned = ImageCleaner.clean(colour);

        assertThat(cleaned.getType()).isEqualTo(BufferedImage.TYPE_BYTE_GRAY);
        assertThat(cleaned.getWidth()).isEqualTo(12);
        assertThat(cleaned.getHeight()).isEqualTo(9);
        assertThat(at(cleaned, 6, 4)).isEqualTo(255);
    }
}
