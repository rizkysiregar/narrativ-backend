package com.rizkysiregar.narrativ.engagement.internal;

import com.rizkysiregar.narrativ.support.PostgresRepositoryTest;
import com.rizkysiregar.narrativ.engagement.EngagementType;
import com.rizkysiregar.narrativ.engagement.internal.EngagementOutboxEntity;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.springframework.data.domain.PageRequest;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EngagementOutboxRepositoryTest extends PostgresRepositoryTest {

    @Autowired
    private EngagementOutboxRepository repository;
    @Autowired
    private TestEntityManager em;
    @Autowired
    private DataSource dataSource;

    private EngagementOutboxEntity row(Instant publishedAt) {
        EngagementOutboxEntity row = EngagementOutboxEntity.of(EngagementType.LIKED, UUID.randomUUID(), UUID.randomUUID(),
                UUID.randomUUID(), Instant.now());
        row.setPublishedAt(publishedAt);
        return em.persistAndFlush(row);
    }

    @Test
    void unpublishedRowsComeOutOldestFirstAndPublishedOnesNeverDo() {
        EngagementOutboxEntity first = row(null);
        row(Instant.now());
        EngagementOutboxEntity second = row(null);
        EngagementOutboxEntity third = row(null);

        List<EngagementOutboxEntity> batch = repository.findUnpublished(PageRequest.of(0, 2));

        assertEquals(List.of(first.getId(), second.getId()), batch.stream().map(EngagementOutboxEntity::getId).toList());
        assertEquals(3, repository.countByPublishedAtIsNull());
        assertEquals(third.getId(), repository.findUnpublished(PageRequest.of(1, 2)).get(0).getId());
    }

    @Test
    void anEmptyOutboxHasNothingToPublish() {
        assertTrue(repository.findUnpublished(PageRequest.of(0, 10)).isEmpty());
        assertEquals(0, repository.countByPublishedAtIsNull());
    }

    @Test
    void publishedRowsOlderThanTheCutoffAreDeletedAndNothingElse() {
        EngagementOutboxEntity oldPublished = row(Instant.now().minusSeconds(10L * 24 * 3600));
        EngagementOutboxEntity recentPublished = row(Instant.now());
        EngagementOutboxEntity unpublished = row(null);

        assertEquals(1, repository.deletePublishedBefore(Instant.now().minusSeconds(3L * 24 * 3600)));
        em.clear();

        assertFalse(repository.existsById(oldPublished.getId()));
        assertTrue(repository.existsById(recentPublished.getId()));
        assertTrue(repository.existsById(unpublished.getId()), "a row Kafka has not got yet is never cleaned up");
    }

    @Test
    void onlyOneTransactionAtATimeHoldsTheRelayLock() throws Exception {
        long key = 7_204_001L;

        assertTrue(repository.tryRelayLock(key), "the first relay gets the lock");

        // another instance runs on its own connection: while the first transaction is open it must be refused
        try (Connection other = dataSource.getConnection()) {
            other.setAutoCommit(false);
            try (Statement statement = other.createStatement();
                 ResultSet result = statement.executeQuery("SELECT pg_try_advisory_xact_lock(" + key + ")")) {
                result.next();
                assertFalse(result.getBoolean(1), "a second relay must not publish at the same time");
            } finally {
                other.rollback();
            }
        }
    }
}
