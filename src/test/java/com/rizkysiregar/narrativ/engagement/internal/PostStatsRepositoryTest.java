package com.rizkysiregar.narrativ.engagement.internal;

import com.rizkysiregar.narrativ.support.RepositoryTestData;
import com.rizkysiregar.narrativ.support.PostgresRepositoryTest;
import com.rizkysiregar.narrativ.engagement.entity.PostStatsEntity;
import com.rizkysiregar.narrativ.post.entity.PostEntity;
import com.rizkysiregar.narrativ.user.entity.UserEntity;
import com.rizkysiregar.narrativ.model.enums.ReportStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/** The SQL behind the Kafka projection: counters moved by deltas, duplicates skipped, and the repair job. */
class PostStatsRepositoryTest extends PostgresRepositoryTest {

    @Autowired
    private PostStatsRepository statsRepository;
    @Autowired
    private TestEntityManager em;

    private RepositoryTestData data;
    private UserEntity author;
    private UserEntity reader;
    private PostEntity post;

    @BeforeEach
    void setUp() {
        data = new RepositoryTestData(em);
        author = data.user("author");
        reader = data.user("reader");
        post = data.post(author, "a post");
    }

    private PostStatsEntity stats(PostEntity of) {
        data.clear();
        return em.find(PostStatsEntity.class, of.getId());
    }

    private void assertCounts(PostEntity of, long likes, long comments, long reports) {
        PostStatsEntity row = stats(of);
        assertEquals(List3.of(likes, comments, reports), List3.of(row.getLikeCount(), row.getCommentCount(), row.getOpenReportCount()));
    }

    /** Three numbers that print together when an assert fails. */
    private record List3(long likes, long comments, long reports) {
        static List3 of(long likes, long comments, long reports) {
            return new List3(likes, comments, reports);
        }
    }

    // ------------------------------------------------------------------ processed events

    @Test
    void anEventIsAppliedOnceAndItsDuplicateIsReportedAsSeen() {
        UUID eventId = UUID.randomUUID();

        assertEquals(1, statsRepository.markEventProcessed(eventId));
        assertEquals(0, statsRepository.markEventProcessed(eventId));
        assertEquals(1, statsRepository.markEventProcessed(UUID.randomUUID()));
    }

    @Test
    void oldProcessedIdsAreDeletedAndRecentOnesStay() {
        UUID old = UUID.randomUUID();
        UUID recent = UUID.randomUUID();
        statsRepository.markEventProcessed(old);
        statsRepository.markEventProcessed(recent);
        em.getEntityManager().createNativeQuery("UPDATE processed_engagement_event SET processed_at = now() - interval '20 days' WHERE event_id = ?1")
                .setParameter(1, old).executeUpdate();

        assertEquals(1, statsRepository.deleteProcessedBefore(Instant.now().minusSeconds(14L * 24 * 3600)));

        assertEquals(0, statsRepository.markEventProcessed(recent), "the recent id is still remembered");
        assertEquals(1, statsRepository.markEventProcessed(old), "the old id is forgotten");
    }

    // ------------------------------------------------------------------ deltas

    @Test
    void theFirstEventCreatesTheRowAndLaterOnesAddToIt() {
        statsRepository.applyDelta(post.getId(), 1, 0, 0);
        statsRepository.applyDelta(post.getId(), 1, 0, 0);
        statsRepository.applyDelta(post.getId(), 0, 1, 0);
        statsRepository.applyDelta(post.getId(), 0, 0, 1);

        assertCounts(post, 2, 1, 1);
    }

    @Test
    void anUnlikeThatArrivesBeforeItsLikeCannotMakeACountNegative() {
        statsRepository.applyDelta(post.getId(), -1, 0, 0);
        assertCounts(post, 0, 0, 0);

        statsRepository.applyDelta(post.getId(), 1, 0, 0);
        statsRepository.applyDelta(post.getId(), -1, 0, 0);
        statsRepository.applyDelta(post.getId(), -1, 0, 0);
        assertCounts(post, 0, 0, 0);
    }

    @Test
    void aCounterIsMovedWithoutTouchingTheOthers() {
        statsRepository.applyDelta(post.getId(), 3, 2, 1);
        statsRepository.applyDelta(post.getId(), -1, 0, 0);

        assertCounts(post, 2, 2, 1);
    }

    @Test
    void anEventForAPostThatNoLongerExistsChangesNothingAndDoesNotFail() {
        UUID gone = UUID.randomUUID();

        assertEquals(0, statsRepository.applyDelta(gone, 1, 0, 0));

        assertNull(em.find(PostStatsEntity.class, gone));
    }

    // ------------------------------------------------------------------ the repair

    private static LocalDateTime longAgo() {
        return LocalDateTime.now().minusDays(30);
    }

    @Test
    void reconcileCountsLikesAndCommentsOfOthersAndOpenReportsOnly() {
        data.like(reader, post);
        data.like(author, post);                         // the author's own like does not count
        data.comment(reader, post, "nice");
        data.comment(author, post, "thanks");            // nor does the author's own comment
        data.report(reader, post, ReportStatus.OPEN);
        data.report(data.user("another"), post, ReportStatus.DISMISSED);   // a closed report is not open

        assertEquals(1, statsRepository.reconcileSince(longAgo()));

        assertCounts(post, 1, 1, 1);
    }

    @Test
    void reconcileFixesAWrongRowAndLeavesACorrectOneAlone() {
        data.like(reader, post);
        statsRepository.applyDelta(post.getId(), 5, 0, 0);     // drifted: really 1

        assertEquals(1, statsRepository.reconcileSince(longAgo()));
        assertCounts(post, 1, 0, 0);

        // a second run finds nothing to fix, so it reports no post as wrong
        assertEquals(0, statsRepository.reconcileSince(longAgo()));
    }

    @Test
    void reconcileGivesNoRowToAPostWithNothingToCount() {
        assertEquals(0, statsRepository.reconcileSince(longAgo()));

        assertNull(stats(post));
    }

    @Test
    void reconcileResetsARowWhoseLikesWereAllRemoved() {
        statsRepository.applyDelta(post.getId(), 2, 0, 0);

        assertEquals(1, statsRepository.reconcileSince(longAgo()));

        assertCounts(post, 0, 0, 0);
    }

    @Test
    void reconcileSkipsDeletedPostsAndPostsOlderThanTheWindow() {
        PostEntity deleted = data.post(author, "deleted");
        deleted.setDeleted(true);
        em.persistAndFlush(deleted);
        data.like(reader, deleted);
        PostEntity oldPost = data.post(author, "old");
        em.getEntityManager().createNativeQuery("UPDATE posts SET created_at = now() - interval '60 days' WHERE id = ?1")
                .setParameter(1, oldPost.getId()).executeUpdate();
        data.like(reader, oldPost);
        data.clear();

        assertEquals(0, statsRepository.reconcileSince(LocalDateTime.now().minusDays(7)));

        assertNull(stats(deleted));
        assertNull(stats(oldPost));
    }
}
