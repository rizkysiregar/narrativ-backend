package com.rizkysiregar.narrativ.user.internal;

import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;

import java.util.UUID;

/**
 * The raw numbers of the admin user detail: live posts, comments, followers and followed users. A read of the posts,
 * comments and follows tables owned by other modules, in one statement, so the user module does not depend on them
 * (read-side exception D34, like D3; docs/modulith-migration.md).
 */
@Repository
@RequiredArgsConstructor
public class UserActivityCountsRepository {

    public record Counts(long posts, long comments, long followers, long following) {
    }

    private final EntityManager entityManager;

    public Counts countsOf(UUID userId) {
        Query query = entityManager.createNativeQuery("""
                SELECT (SELECT COUNT(*) FROM posts WHERE user_id = :userId AND is_deleted = false),
                       (SELECT COUNT(*) FROM comments WHERE user_id = :userId),
                       (SELECT COUNT(*) FROM follows WHERE followed_id = :userId),
                       (SELECT COUNT(*) FROM follows WHERE follower_id = :userId)
                """);
        query.setParameter("userId", userId);
        Object[] row = (Object[]) query.getSingleResult();
        return new Counts(((Number) row[0]).longValue(), ((Number) row[1]).longValue(),
                ((Number) row[2]).longValue(), ((Number) row[3]).longValue());
    }
}
