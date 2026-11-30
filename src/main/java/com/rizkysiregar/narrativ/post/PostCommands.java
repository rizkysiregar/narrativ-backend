package com.rizkysiregar.narrativ.post;

import com.rizkysiregar.narrativ.post.entity.PostEntity;

import java.util.UUID;

/**
 * The changes to posts that other modules trigger. They run in the caller's transaction, so they succeed or fail
 * with the request that asked for them (docs/modulith-migration.md, D28). They throw {@code BusinessException}
 * (404 unknown post, 409 wrong state) like the admin endpoints did.
 */
public interface PostCommands {

    /** Pins the comment on top of the post, replacing the one that was pinned; null unpins. */
    void setPinnedComment(UUID postId, UUID commentId);

    /**
     * Hides the post from everybody but its author. 409 when the owner deleted it or it is already taken down.
     *
     * @return the saved post
     */
    PostEntity takeDown(UUID postId, UUID adminId, String reason);

    /** Shows a taken down post again. 409 when the owner deleted it meanwhile or it is not taken down. */
    PostEntity restore(UUID postId);

    /**
     * Removes the post row and its media rows, whatever the post's state, and deletes the media files from object
     * storage once the transaction committed. The caller deals with what references the post (likes, comments,
     * reports) before.
     */
    HardDeletedPost hardDelete(UUID postId);
}
