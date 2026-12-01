package com.rizkysiregar.narrativ.engagement.internal;

import com.rizkysiregar.narrativ.engagement.EngagementType;
import com.rizkysiregar.narrativ.user.events.UserDeleted;
import lombok.RequiredArgsConstructor;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * What a deleted account leaves in engagement: its comments lose their text, its likes go. Synchronous, in the
 * transaction of the deletion (D4), because the outbox rows must commit with the change (ADR 0001).
 */
@Component
@RequiredArgsConstructor
class UserDeletedEngagementCleanup {

    static final String DELETED_COMMENT_TEXT = "[deleted]";

    private final CommentRepository commentRepository;
    private final LikeRepository likeRepository;
    private final EngagementOutbox engagementOutbox;

    @EventListener
    void onDeleted(UserDeleted event) {
        UUID userId = event.userId();
        commentRepository.overwriteContentByUserId(userId, DELETED_COMMENT_TEXT);
        // the likes this account gave to other people's posts disappear, so each is an unlike for post_stats
        likeRepository.findPostsLikedOfOthers(userId).forEach(liked ->
                engagementOutbox.record(EngagementType.UNLIKED, liked.postId(), liked.authorId(), userId));
        likeRepository.deleteAllByUserId(userId);
    }
}
