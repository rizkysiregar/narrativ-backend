package com.rizkysiregar.narrativ.engagement;

import com.rizkysiregar.narrativ.engagement.entity.CommentEntity;

import java.util.UUID;

/**
 * The changes to comments and likes that other modules trigger. They run in the caller's transaction, so they succeed
 * or fail with the request that asked for them (docs/modulith-migration.md, D29). They throw {@code BusinessException}
 * (404 unknown comment, 409 wrong state) like the admin endpoints did.
 */
public interface CommentCommands {

    /** Hides the comment. 409 when it is already taken down. @return the saved comment */
    CommentEntity takeDown(UUID commentId, UUID adminId, String reason);

    /** Shows a taken down comment again. 409 when it is not taken down. */
    CommentEntity restore(UUID commentId);

    /**
     * Removes every like and every comment of the post (for the hard delete of the post, which comes right after in
     * the same transaction).
     */
    RemovedEngagement deleteAllOfPost(UUID postId);
}
