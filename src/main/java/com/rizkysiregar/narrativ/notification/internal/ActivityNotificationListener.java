package com.rizkysiregar.narrativ.notification.internal;

import com.rizkysiregar.narrativ.engagement.events.CommentPinned;
import com.rizkysiregar.narrativ.engagement.events.PostUnliked;
import com.rizkysiregar.narrativ.social.events.UserFollowed;
import com.rizkysiregar.narrativ.social.events.UserUnfollowed;
import lombok.RequiredArgsConstructor;
import org.springframework.context.event.EventListener;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;

/**
 * What the notification module does when social and engagement report something that concerns another user (D19,
 * D33 in docs/modulith-migration.md; neither of them calls this module).
 *
 * <ul>
 *   <li>A follow and a pinned comment are sent on to RabbitMQ, where {@link ActivityConsumer} writes the inbox row
 *       and the push. These two listeners run after the commit on the module listener executor, and their events are
 *       kept in the event publication registry until the broker accepted the message, so a crash or a broker outage no
 *       longer loses them; the consumer deduplicates a redelivery.</li>
 *   <li>An unfollow and an unlike drop the inbox row they made obsolete, synchronously in the transaction of the
 *       change, as before.</li>
 * </ul>
 */
@Component
@RequiredArgsConstructor
public class ActivityNotificationListener {

    private final ActivityEventPublisher activityEventPublisher;
    private final NotificationInboxService inboxService;

    @ApplicationModuleListener
    public void onFollowed(UserFollowed event) {
        activityEventPublisher.publish(ActivityEvent.builder()
                .type(NotificationType.FOLLOWED)
                .recipientId(event.followedId())
                .actorId(event.followerId())
                .actorUsername(event.followerUsername())
                .build());
    }

    @ApplicationModuleListener
    public void onCommentPinned(CommentPinned event) {
        activityEventPublisher.publish(ActivityEvent.builder()
                .type(NotificationType.COMMENT_PINNED)
                .recipientId(event.commenterId())
                .actorId(event.postOwnerId())
                .actorUsername(event.postOwnerUsername())
                .postId(event.postId())
                .commentId(event.commentId())
                .preview(event.preview())
                .build());
    }

    @EventListener
    void onUnfollowed(UserUnfollowed event) {
        inboxService.removeFollow(event.followedId(), event.followerId());
    }

    @EventListener
    void onUnliked(PostUnliked event) {
        inboxService.removeLike(event.postId(), event.likerId());
    }
}
