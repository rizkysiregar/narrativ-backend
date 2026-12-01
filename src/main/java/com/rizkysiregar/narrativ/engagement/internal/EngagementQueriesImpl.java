package com.rizkysiregar.narrativ.engagement.internal;

import com.rizkysiregar.narrativ.common.util.LikePatterns;
import com.rizkysiregar.narrativ.engagement.CommentAdminCriteria;
import com.rizkysiregar.narrativ.engagement.EngagementQueries;
import com.rizkysiregar.narrativ.engagement.entity.CommentEntity;
import com.rizkysiregar.narrativ.post.PostCountDTO;
import jakarta.persistence.criteria.Predicate;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/** The engagement module's read API on top of its repositories. */
@Service
@RequiredArgsConstructor
class EngagementQueriesImpl implements EngagementQueries {

    private final LikeRepository likeRepository;
    private final CommentRepository commentRepository;

    @Override
    public Optional<CommentEntity> findCommentById(UUID id) {
        return commentRepository.findById(id);
    }

    @Override
    public long countLikesOfPost(UUID postId) {
        return likeRepository.countByPostId(postId);
    }

    @Override
    public long countCommentsOfPost(UUID postId) {
        return commentRepository.countByPostId(postId);
    }

    @Override
    public Map<UUID, Long> likeCountsByPost(List<UUID> postIds) {
        return likeRepository.countByPostIds(postIds).stream()
                .collect(Collectors.toMap(PostCountDTO::postId, PostCountDTO::count));
    }

    @Override
    public Map<UUID, Long> commentCountsByPost(List<UUID> postIds, UUID viewerId) {
        return commentRepository.countByPostIds(postIds, viewerId).stream()
                .collect(Collectors.toMap(PostCountDTO::postId, PostCountDTO::count));
    }

    @Override
    public Set<UUID> likedPostIds(UUID userId, List<UUID> postIds) {
        return new HashSet<>(likeRepository.findLikedPostIds(userId, postIds));
    }

    @Override
    public boolean hasLiked(UUID userId, UUID postId) {
        return likeRepository.existsByUserIdAndPostId(userId, postId);
    }

    @Override
    public Page<CommentEntity> searchCommentsForAdmin(CommentAdminCriteria criteria, Pageable pageable) {
        return commentRepository.findAll((root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (criteria.postId() != null) {
                predicates.add(cb.equal(root.get("post").get("id"), criteria.postId()));
            }
            if (criteria.authorId() != null) {
                predicates.add(cb.equal(root.get("user").get("id"), criteria.authorId()));
            }
            if (criteria.moderationStatus() != null) {
                predicates.add(cb.equal(root.get("moderationStatus"), criteria.moderationStatus()));
            }
            if (criteria.keyword() != null && !criteria.keyword().isBlank()) {
                predicates.add(cb.like(cb.lower(root.get("content")), LikePatterns.contains(criteria.keyword()), LikePatterns.ESCAPE));
            }
            return cb.and(predicates.toArray(new Predicate[0]));
        }, pageable);
    }
}
