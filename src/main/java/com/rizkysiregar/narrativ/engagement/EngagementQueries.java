package com.rizkysiregar.narrativ.engagement;

import com.rizkysiregar.narrativ.engagement.entity.CommentEntity;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * How other modules read likes and comments. The engagement module owns the likes and comments tables; nobody
 * outside it uses its repositories (docs/modulith-migration.md, D29).
 */
public interface EngagementQueries {

    Optional<CommentEntity> findCommentById(UUID id);

    /** Every like of the post, whoever gave it (the raw number of the admin view). */
    long countLikesOfPost(UUID postId);

    /** Every comment of the post, whatever its state (the raw number of the admin view). */
    long countCommentsOfPost(UUID postId);

    /** Likes per post for the given posts; a post without likes is not in the map. */
    Map<UUID, Long> likeCountsByPost(List<UUID> postIds);

    /**
     * Comments per post as {@code viewerId} sees them (not those of banned or blocked users); a post without visible
     * comments is not in the map.
     */
    Map<UUID, Long> commentCountsByPost(List<UUID> postIds, UUID viewerId);

    /** Which of the given posts the user liked. */
    Set<UUID> likedPostIds(UUID userId, List<UUID> postIds);

    boolean hasLiked(UUID userId, UUID postId);

    /** The admin comment list (D30); the caller maps the comments to its own view. */
    Page<CommentEntity> searchCommentsForAdmin(CommentAdminCriteria criteria, Pageable pageable);
}
