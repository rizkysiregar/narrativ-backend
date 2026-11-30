package com.rizkysiregar.narrativ.social;

import org.springframework.data.domain.Pageable;

import java.util.List;
import java.util.UUID;

/**
 * Who follows whom, for the modules that fan out to followers or rank by familiarity (docs/modulith-migration.md,
 * Phase 2). "Active" follows are those between two active users.
 */
public interface FollowQueries {

    boolean existsActiveFollow(UUID followerId, UUID followedId);

    /** A page of the active followers of {@code followedId}, by follower id. */
    List<UUID> findActiveFollowerIdsByFollowedId(UUID followedId, Pageable pageable);

    /** The next page of {@link #findActiveFollowerIdsByFollowedId}, after {@code afterFollowerId}. */
    List<UUID> findActiveFollowerIdsByFollowedIdAfter(UUID followedId, UUID afterFollowerId, Pageable pageable);

    /** Which of {@code userIds} the follower follows. */
    List<UUID> findFollowedIdsAmong(UUID followerId, List<UUID> userIds);

    long countByFollowedId(UUID followedId);

    long countByFollowerId(UUID followerId);
}
