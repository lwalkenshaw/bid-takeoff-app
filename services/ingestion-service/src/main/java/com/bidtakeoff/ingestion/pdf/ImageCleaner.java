package com.bidtakeoff.ingestion.pdf;

import java.awt.Graphics;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferByte;

/**
 * Cleans a scanned page before OCR: a median filter removes salt-and-pepper noise, then a
 * threshold turns every pixel black or white. Speckle from cheap scanners wrecks table
 * detection in Tesseract, and this usually raises its confidence by a wide margin.
 */
public final class ImageCleaner {

    static final int WINDOW = 5;
    static final int THRESHOLD = 170;

    private ImageCleaner() {
    }

    public static BufferedImage clean(BufferedImage source) {
        int width = source.getWidth();
        int height = source.getHeight();
        byte[] gray = toGray(source);
        byte[] out = new byte[gray.length];
        int radius = WINDOW / 2;
        int[] window = new int[WINDOW * WINDOW];

        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                // Collect the neighbourhood, keeping it sorted as it is filled; the middle value
                // is the median. Pixels past the edge are clamped to the nearest row or column.
                int count = 0;
                for (int dy = -radius; dy <= radius; dy++) {
                    int row = Math.min(height - 1, Math.max(0, y + dy)) * width;
                    for (int dx = -radius; dx <= radius; dx++) {
                        int value = gray[row + Math.min(width - 1, Math.max(0, x + dx))] & 0xFF;
                        int i = count++;
                        while (i > 0 && window[i - 1] > value) {
                            window[i] = window[i - 1];
                            i--;
                        }
                        window[i] = value;
                    }
                }
                out[y * width + x] = (byte) (window[window.length / 2] >= THRESHOLD ? 255 : 0);
            }
        }

        BufferedImage result = new BufferedImage(width, height, BufferedImage.TYPE_BYTE_GRAY);
        System.arraycopy(out, 0, ((DataBufferByte) result.getRaster().getDataBuffer()).getData(), 0, out.length);
        return result;
    }

    private static byte[] toGray(BufferedImage source) {
        BufferedImage gray = source;
        if (source.getType() != BufferedImage.TYPE_BYTE_GRAY) {
            gray = new BufferedImage(source.getWidth(), source.getHeight(), BufferedImage.TYPE_BYTE_GRAY);
            Graphics graphics = gray.getGraphics();
            graphics.drawImage(source, 0, 0, null);
            graphics.dispose();
        }
        return ((DataBufferByte) gray.getRaster().getDataBuffer()).getData().clone();
    }
}
