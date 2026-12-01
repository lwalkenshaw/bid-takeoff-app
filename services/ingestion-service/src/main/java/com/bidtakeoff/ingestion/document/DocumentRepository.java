package com.bidtakeoff.ingestion.document;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface DocumentRepository extends JpaRepository<Document, String> {

    Optional<Document> findBySha256(String sha256);

    List<Document> findAllByOrderByUploadedAtDesc();

    @Query("select d.id from Document d where d.status = com.bidtakeoff.ingestion.document.DocumentStatus.INGESTING "
            + "and (d.startedAt is null or d.startedAt < :cutoff)")
    List<String> findStaleIds(@Param("cutoff") Instant cutoff);

    /**
     * Takes over a stale document. The condition is repeated in the update, so of two instances
     * that both saw it as stale, only one gets a row count of 1 and reads it.
     */
    @Modifying
    @Query("update Document d set d.startedAt = :now where d.id = :id "
            + "and d.status = com.bidtakeoff.ingestion.document.DocumentStatus.INGESTING "
            + "and (d.startedAt is null or d.startedAt < :cutoff)")
    int claimStale(@Param("id") String id, @Param("cutoff") Instant cutoff, @Param("now") Instant now);
}
