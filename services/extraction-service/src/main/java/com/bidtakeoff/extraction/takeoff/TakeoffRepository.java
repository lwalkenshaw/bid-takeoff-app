package com.bidtakeoff.extraction.takeoff;

import java.time.Instant;
import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface TakeoffRepository extends JpaRepository<Takeoff, String> {

    @Query("select t.documentId from Takeoff t where t.status = com.bidtakeoff.extraction.takeoff.TakeoffStatus.EXTRACTING "
            + "and (t.startedAt is null or t.startedAt < :cutoff)")
    List<String> findStaleIds(@Param("cutoff") Instant cutoff);

    /**
     * Takes over a stale extraction. The condition is repeated in the update, so of two instances
     * that both saw it as stale, only one gets a row count of 1 and runs it.
     */
    @Modifying
    @Query("update Takeoff t set t.startedAt = :now where t.documentId = :id "
            + "and t.status = com.bidtakeoff.extraction.takeoff.TakeoffStatus.EXTRACTING "
            + "and (t.startedAt is null or t.startedAt < :cutoff)")
    int claimStale(@Param("id") String id, @Param("cutoff") Instant cutoff, @Param("now") Instant now);
}
