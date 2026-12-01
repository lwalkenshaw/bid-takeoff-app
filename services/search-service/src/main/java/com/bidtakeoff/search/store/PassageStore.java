package com.bidtakeoff.search.store;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import com.bidtakeoff.search.passage.Passage;

/**
 * Passages and their vectors, in Postgres with pgvector. Plain SQL: the vector column and the
 * distance operator are the whole point of this table, and JPA has no word for either.
 */
@Repository
public class PassageStore {

    private final JdbcTemplate jdbc;

    public PassageStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public record IndexedDocument(String id, String filename, String sha256, int passages, int embedded, Instant indexedAt,
            String embeddingError) {
    }

    /** @param similarity cosine similarity, 1 = same direction */
    public record VectorMatch(String id, double similarity) {
    }

    /** Replaces everything stored for the document. Call inside a transaction. */
    public void replaceDocument(String documentId, String filename, String sha256, List<Passage> passages, Instant now) {
        jdbc.update("DELETE FROM search.document WHERE id = ?", documentId); // passages go with it
        jdbc.update("INSERT INTO search.document (id, filename, sha256, passage_count, indexed_at) VALUES (?, ?, ?, ?, ?)",
                documentId, filename, sha256, passages.size(), Timestamp.from(now));
        jdbc.batchUpdate("""
                INSERT INTO search.passage (id, document_id, position, page, section, heading, content, start_offset, end_offset)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)""", passages, 100, (statement, passage) -> {
                    statement.setString(1, passage.id());
                    statement.setString(2, documentId);
                    statement.setInt(3, passages.indexOf(passage));
                    statement.setInt(4, passage.page());
                    statement.setString(5, passage.section());
                    statement.setString(6, passage.heading());
                    statement.setString(7, passage.text());
                    statement.setInt(8, passage.start());
                    statement.setInt(9, passage.end());
                });
    }

    public void saveEmbeddings(String model, Map<String, float[]> vectorsByPassageId) {
        List<Map.Entry<String, float[]>> entries = List.copyOf(vectorsByPassageId.entrySet());
        jdbc.batchUpdate("UPDATE search.passage SET embedding = ?::vector, embedding_model = ? WHERE id = ?", entries, 100,
                (statement, entry) -> {
                    statement.setString(1, literal(entry.getValue()));
                    statement.setString(2, model);
                    statement.setString(3, entry.getKey());
                });
    }

    public void saveEmbeddingError(String documentId, String reason) {
        jdbc.update("UPDATE search.document SET embedding_error = ? WHERE id = ?", reason, documentId);
    }

    /** Passages of a document that have no vector from this model yet. */
    public List<Passage> unembedded(String documentId, String model) {
        return jdbc.query("""
                SELECT p.id, p.document_id, d.filename, p.page, p.section, p.heading, p.content, p.start_offset, p.end_offset
                FROM search.passage p JOIN search.document d ON d.id = p.document_id
                WHERE p.document_id = ? AND (p.embedding IS NULL OR p.embedding_model IS DISTINCT FROM ?)
                ORDER BY p.position""",
                (row, n) -> new Passage(row.getString("id"), row.getString("document_id"), row.getString("filename"),
                        row.getInt("page"), row.getString("section"), row.getString("heading"), row.getString("content"),
                        row.getInt("start_offset"), row.getInt("end_offset")),
                documentId, model);
    }

    /** Ids of documents with at least one passage that has no vector from this model. */
    public List<String> documentsMissingVectors(String model) {
        return jdbc.queryForList("""
                SELECT DISTINCT document_id FROM search.passage
                WHERE embedding IS NULL OR embedding_model IS DISTINCT FROM ?""", String.class, model);
    }

    public boolean exists(String documentId) {
        Integer count = jdbc.queryForObject("SELECT count(*) FROM search.document WHERE id = ?", Integer.class, documentId);
        return count != null && count > 0;
    }

    /** Passages of one document, or of every document when {@code documentId} is null, in reading order. */
    public List<Passage> passages(String documentId) {
        return jdbc.query("""
                SELECT p.id, p.document_id, d.filename, p.page, p.section, p.heading, p.content, p.start_offset, p.end_offset
                FROM search.passage p JOIN search.document d ON d.id = p.document_id
                WHERE (?::text IS NULL OR p.document_id = ?)
                ORDER BY d.indexed_at, p.document_id, p.position""",
                (row, n) -> new Passage(row.getString("id"), row.getString("document_id"), row.getString("filename"),
                        row.getInt("page"), row.getString("section"), row.getString("heading"), row.getString("content"),
                        row.getInt("start_offset"), row.getInt("end_offset")),
                documentId, documentId);
    }

    public List<IndexedDocument> documents() {
        return jdbc.query("""
                SELECT d.id, d.filename, d.sha256, d.passage_count, d.indexed_at, d.embedding_error,
                       (SELECT count(*) FROM search.passage p WHERE p.document_id = d.id AND p.embedding IS NOT NULL) AS embedded
                FROM search.document d ORDER BY d.indexed_at, d.id""",
                (row, n) -> new IndexedDocument(row.getString("id"), row.getString("filename"), row.getString("sha256").trim(),
                        row.getInt("passage_count"), row.getInt("embedded"), row.getTimestamp("indexed_at").toInstant(),
                        row.getString("embedding_error")));
    }

    /**
     * The passages nearest to the query vector. {@code <=>} is cosine distance, so similarity is 1 minus it.
     *
     * An HNSW index finds its nearest candidates first and applies the WHERE clause after. With
     * a filter that keeps few rows (one document out of many), that can leave fewer results than
     * asked for, or none. Iterative scan makes the index keep going until the limit is met.
     * SET LOCAL lasts for this transaction only.
     */
    @Transactional(readOnly = true)
    public List<VectorMatch> nearest(String model, float[] queryVector, String documentId, int limit) {
        String vector = literal(queryVector);
        jdbc.execute("SET LOCAL hnsw.iterative_scan = 'strict_order'");
        return jdbc.query("""
                SELECT id, 1 - (embedding <=> ?::vector) AS similarity
                FROM search.passage
                WHERE embedding_model = ? AND embedding IS NOT NULL AND (?::text IS NULL OR document_id = ?)
                ORDER BY embedding <=> ?::vector
                LIMIT ?""",
                (row, n) -> new VectorMatch(row.getString("id"), row.getDouble("similarity")),
                vector, model, documentId, documentId, vector, limit);
    }

    private static String literal(float[] vector) {
        StringBuilder text = new StringBuilder("[");
        for (int i = 0; i < vector.length; i++) {
            if (i > 0) {
                text.append(',');
            }
            text.append(vector[i]);
        }
        return text.append(']').toString();
    }
}
