package com.rizkysiregar.narrativ.post.internal;

import com.rizkysiregar.narrativ.common.util.LikePatterns;
import com.rizkysiregar.narrativ.post.MediaType;
import com.rizkysiregar.narrativ.post.PostAdminCriteria;
import com.rizkysiregar.narrativ.post.PostQueries;
import com.rizkysiregar.narrativ.post.entity.PostEntity;
import com.rizkysiregar.narrativ.post.entity.PostMediaEntity;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** The post module's read API on top of its repositories. */
@Service
@RequiredArgsConstructor
class PostQueriesImpl implements PostQueries {

    private final PostCrudRepository postCrudRepository;
    private final PostMediaRepository postMediaRepository;

    @Override
    public Optional<PostEntity> findById(UUID id) {
        return postCrudRepository.findById(id);
    }

    @Override
    public Optional<PostEntity> findInteractableById(UUID id) {
        return postCrudRepository.findInteractableById(id);
    }

    @Override
    public boolean existsInteractableById(UUID id) {
        return postCrudRepository.existsInteractableById(id);
    }

    @Override
    public Optional<UUID> findAuthorIdById(UUID id) {
        return postCrudRepository.findAuthorIdById(id);
    }

    @Override
    public PostEntity getReferenceById(UUID id) {
        return postCrudRepository.getReferenceById(id);
    }

    @Override
    public List<PostMediaEntity> findMediaOfPost(UUID postId) {
        return postMediaRepository.findByPostIdOrderByPositionAsc(postId);
    }

    @Override
    public List<PostMediaEntity> findMediaOfPosts(Collection<UUID> postIds) {
        return postMediaRepository.findByPostIdInOrderByPostIdAscPositionAsc(postIds);
    }

    @Override
    public Page<PostEntity> searchForAdmin(PostAdminCriteria criteria, Pageable pageable) {
        return postCrudRepository.findAll((root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (criteria.authorId() != null) {
                predicates.add(cb.equal(root.get("user").get("id"), criteria.authorId()));
            }
            if (criteria.mediaType() != null) {
                predicates.add(hasMedia(root, query, cb, criteria.mediaType()));
            }
            if (criteria.hasMedia() != null) {
                Predicate any = hasMedia(root, query, cb, null);
                predicates.add(criteria.hasMedia() ? any : cb.not(any));
            }
            if (criteria.moderationStatus() != null) {
                predicates.add(cb.equal(root.get("moderationStatus"), criteria.moderationStatus()));
            }
            if (criteria.deleted() != null) {
                predicates.add(criteria.deleted() ? cb.isTrue(root.get("isDeleted")) : cb.isFalse(root.get("isDeleted")));
            }
            if (criteria.keyword() != null && !criteria.keyword().isBlank()) {
                predicates.add(cb.like(cb.lower(root.get("caption")), LikePatterns.contains(criteria.keyword()), LikePatterns.ESCAPE));
            }
            if (criteria.createdFrom() != null) {
                predicates.add(cb.greaterThanOrEqualTo(root.get("createdAt"), criteria.createdFrom()));
            }
            if (criteria.createdBefore() != null) {
                predicates.add(cb.lessThan(root.get("createdAt"), criteria.createdBefore()));
            }
            return cb.and(predicates.toArray(new Predicate[0]));
        }, pageable);
    }

    /** True when the post has a media, of the given type when one is passed. */
    private static Predicate hasMedia(Root<PostEntity> post, CriteriaQuery<?> query, CriteriaBuilder cb, MediaType type) {
        Subquery<Integer> sub = query.subquery(Integer.class);
        Root<PostMediaEntity> media = sub.from(PostMediaEntity.class);
        Predicate samePost = cb.equal(media.get("postId"), post.get("id"));
        sub.select(cb.literal(1)).where(type == null ? samePost : cb.and(samePost, cb.equal(media.get("mediaType"), type)));
        return cb.exists(sub);
    }
}
