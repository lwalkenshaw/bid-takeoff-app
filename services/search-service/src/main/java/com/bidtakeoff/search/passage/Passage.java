package com.bidtakeoff.search.passage;

/**
 * A piece of a page small enough to cite: a spec paragraph or one schedule row.
 *
 * @param id      document, page and character offset, so the same passage always has the same id
 * @param section CSI MasterFormat section the passage belongs to, when known
 * @param start   offset of {@code text} in the page text, so the passage can be highlighted
 */
public record Passage(String id, String documentId, String filename, int page, String section, String heading,
        String text, int start, int end) {

    public static String id(String documentId, int page, int start) {
        return documentId + ":" + page + ":" + start;
    }
}
