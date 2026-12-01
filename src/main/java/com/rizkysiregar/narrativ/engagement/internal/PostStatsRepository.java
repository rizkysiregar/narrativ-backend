package com.rizkysiregar.narrativ.engagement.internal;

import com.rizkysiregar.narrativ.engagement.entity.PostStatsEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * The write side of post_stats and of the projector's bookkeeping, all as SQL: the counters are moved by deltas in
 * one statement (no read-modify-write race between two consumers), and the numbers never pass through an entity.
 * Every method that changes data needs a surrounding transaction.
 */
@Repository
public interface PostStatsRepository extends JpaRepository<PostStatsEntity, UUID> {

    /**
     * Records that an event was applied. 1 means this is the first time, 0 means it was applied before and the caller
     * must skip it. Done in the same transaction as the counter update, so either both happen or neither does.
     */
    @Modifying
    @Query(value = """
            INSERT INTO processed_engagement_event (event_id, processed_at) VALUES (:eventId, now())
            ON CONFLICT (event_id) DO NOTHING
            """, nativeQuery = true)
    int markEventProcessed(@Param("eventId") UUID eventId);

    /**
     * Adds the deltas to the counters of a post, creating its row on the first event. A counter never goes below 0
     * (an unlike that arrives before the like it undoes cannot make a negative count). A post that does not exist
     * (hard deleted since) changes nothing: the insert selects from posts.
     */
    @Modifying
    @Query(value = """
            INSERT INTO post_stats (post_id, like_count, comment_count, open_report_count, updated_at)
            SELECT p.id, GREATEST(CAST(:likes AS bigint), 0), GREATEST(CAST(:comments AS bigint), 0),
                   GREATEST(CAST(:reports AS bigint), 0), now()
            FROM posts p WHERE p.id = :postId
            ON CONFLICT (post_id) DO UPDATE SET
                like_count        = GREATEST(post_stats.like_count + CAST(:likes AS bigint), 0),
                comment_count     = GREATEST(post_stats.comment_count + CAST(:comments AS bigint), 0),
                open_report_count = GREATEST(post_stats.open_report_count + CAST(:reports AS bigint), 0),
                updated_at        = now()
            """, nativeQuery = true)
    int applyDelta(@Param("postId") UUID postId, @Param("likes") long likes, @Param("comments") long comments,
                   @Param("reports") long reports);

    /**
     * Recomputes the counters of the posts created since {@code since} from the likes, comments and reports
     * themselves, and returns how many posts were wrong (or missing). It is the repair for a change that did not go
     * through an event, and the definition the projector must agree with: likes and comments by somebody else than
     * the author, and the open reports on the post. A post with nothing to count and no row yet gets no row.
     */
    @Modifying
    @Query(value = """
            INSERT INTO post_stats (post_id, like_count, comment_count, open_report_count, updated_at)
            SELECT x.post_id, x.likes, x.comments, x.reports, now()
            FROM (SELECT p.id AS post_id,
                         (SELECT count(*) FROM likes l WHERE l.post_id = p.id AND l.user_id <> p.user_id) AS likes,
                         (SELECT count(*) FROM comments c WHERE c.post_id = p.id AND c.user_id <> p.user_id) AS comments,
                         (SELECT count(*) FROM reports r WHERE r.target_type = 'POST' AND r.target_id = p.id AND r.status = 'OPEN') AS reports
                  FROM posts p WHERE p.created_at >= :since AND p.is_deleted = false) x
            WHERE x.likes > 0 OR x.comments > 0 OR x.reports > 0
               OR EXISTS (SELECT 1 FROM post_stats s WHERE s.post_id = x.post_id)
            ON CONFLICT (post_id) DO UPDATE SET
                like_count        = EXCLUDED.like_count,
                comment_count     = EXCLUDED.comment_count,
                open_report_count = EXCLUDED.open_report_count,
                updated_at        = now()
            WHERE (post_stats.like_count, post_stats.comment_count, post_stats.open_report_count)
                  IS DISTINCT FROM (EXCLUDED.like_count, EXCLUDED.comment_count, EXCLUDED.open_report_count)
            """, nativeQuery = true)
    int reconcileSince(@Param("since") LocalDateTime since);

    @Modifying
    @Query(value = "DELETE FROM processed_engagement_event WHERE processed_at < :before", nativeQuery = true)
    int deleteProcessedBefore(@Param("before") Instant before);
}
