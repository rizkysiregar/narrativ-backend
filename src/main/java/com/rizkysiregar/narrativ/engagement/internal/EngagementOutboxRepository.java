package com.rizkysiregar.narrativ.engagement.internal;

import com.rizkysiregar.narrativ.engagement.internal.EngagementOutboxEntity;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;

@Repository
public interface EngagementOutboxRepository extends JpaRepository<EngagementOutboxEntity, Long> {

    /** The oldest rows Kafka has not got yet, in the order they were written. */
    @Query("SELECT e FROM EngagementOutboxEntity e WHERE e.publishedAt IS NULL ORDER BY e.id")
    List<EngagementOutboxEntity> findUnpublished(Pageable page);

    long countByPublishedAtIsNull();

    /**
     * Takes the relay lock for the rest of the current transaction; false when another instance holds it. Only one
     * relay publishes at a time, which is what keeps the events of one post in the order they were written.
     */
    @Query(value = "SELECT pg_try_advisory_xact_lock(:key)", nativeQuery = true)
    boolean tryRelayLock(@Param("key") long key);

    @Modifying
    @Query("DELETE FROM EngagementOutboxEntity e WHERE e.publishedAt IS NOT NULL AND e.publishedAt < :before")
    int deletePublishedBefore(@Param("before") Instant before);
}
