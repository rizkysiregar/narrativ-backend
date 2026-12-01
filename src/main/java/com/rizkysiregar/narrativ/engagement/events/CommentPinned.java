package com.rizkysiregar.narrativ.engagement.events;

import java.util.UUID;

/**
 * The owner of a post pinned the comment of somebody else. The notification module tells the commenter; it is not
 * published when the owner pins their own comment.
 */
public record CommentPinned(UUID postId, UUID commentId, UUID commenterId, UUID postOwnerId, String postOwnerUsername,
                            String preview) {
}
