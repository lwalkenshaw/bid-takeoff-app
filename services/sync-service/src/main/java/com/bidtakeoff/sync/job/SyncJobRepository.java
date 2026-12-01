package com.bidtakeoff.sync.job;

import java.time.Instant;
import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.QueryHints;

import jakarta.persistence.LockModeType;
import jakarta.persistence.QueryHint;

public interface SyncJobRepository extends JpaRepository<SyncJob, String> {

    /**
     * Jobs whose next attempt is due, locked for this transaction with SKIP LOCKED (lock timeout
     * -2), so two instances of this service never take the same job.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @QueryHints(@QueryHint(name = "jakarta.persistence.lock.timeout", value = "-2"))
    List<SyncJob> findTop10ByStatusAndNextAttemptAtLessThanEqualOrderByNextAttemptAt(SyncStatus status, Instant now);

    List<SyncJob> findAllByOrderByCreatedAtDesc();
}
