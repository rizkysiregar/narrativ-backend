package com.rizkysiregar.narrativ.post;

import com.rizkysiregar.narrativ.post.entity.PostEntity;
import com.rizkysiregar.narrativ.post.entity.PostMediaEntity;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * How other modules read posts and their media. The post module owns the posts and post_media tables; nobody outside
 * it uses its repositories (docs/modulith-migration.md, D28).
 */
public interface PostQueries {

    /** A post in any state (deleted and taken down ones included). */
    Optional<PostEntity> findById(UUID id);

    /**
     * A post other users can still interact with (like, comment): not deleted, its author not banned and not taken
     * down. A taken down post is still listed, but nothing new can be added to it.
     */
    Optional<PostEntity> findInteractableById(UUID id);

    boolean existsInteractableById(UUID id);

    /**
     * Who wrote a post, whatever its state: engagement events carry the author, and an unlike or a closed report
     * still has to be recorded for a post that was taken down since.
     */
    Optional<UUID> findAuthorIdById(UUID id);

    /** A reference for a JPA association (D2), without loading the post. */
    PostEntity getReferenceById(UUID id);

    /** The media of one post in display order. */
    List<PostMediaEntity> findMediaOfPost(UUID postId);

    /** The media of the given posts, by post id and then display order, loaded with one query. */
    List<PostMediaEntity> findMediaOfPosts(Collection<UUID> postIds);

    /** The admin post list (D30); the caller maps the posts to its own view. */
    Page<PostEntity> searchForAdmin(PostAdminCriteria criteria, Pageable pageable);
}
