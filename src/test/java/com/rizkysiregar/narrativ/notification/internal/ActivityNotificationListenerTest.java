package com.rizkysiregar.narrativ.notification.internal;

import com.rizkysiregar.narrativ.engagement.events.CommentPinned;
import com.rizkysiregar.narrativ.engagement.events.PostUnliked;
import com.rizkysiregar.narrativ.social.events.UserFollowed;
import com.rizkysiregar.narrativ.social.events.UserUnfollowed;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.event.EventListener;
import org.springframework.modulith.events.ApplicationModuleListener;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

@ExtendWith(MockitoExtension.class)
class ActivityNotificationListenerTest {

    @Mock
    private ActivityEventPublisher activityEventPublisher;
    @Mock
    private NotificationInboxService inboxService;

    @InjectMocks
    private ActivityNotificationListener listener;

    private final UUID follower = UUID.randomUUID();
    private final UUID followed = UUID.randomUUID();
    private final UUID post = UUID.randomUUID();

    @Test
    void aFollowBecomesAnActivityEventForTheFollowedUser() {
        listener.onFollowed(new UserFollowed(follower, "ani", followed));

        ArgumentCaptor<ActivityEvent> event = ArgumentCaptor.forClass(ActivityEvent.class);
        verify(activityEventPublisher).publish(event.capture());
        assertEquals(NotificationType.FOLLOWED, event.getValue().getType());
        assertEquals(followed, event.getValue().getRecipientId());
        assertEquals(follower, event.getValue().getActorId());
        assertEquals("ani", event.getValue().getActorUsername());
        assertNull(event.getValue().getPostId());
        verifyNoInteractions(inboxService);
    }

    @Test
    void aPinnedCommentBecomesAnActivityEventForTheCommenter() {
        UUID comment = UUID.randomUUID();
        UUID commenter = UUID.randomUUID();
        UUID owner = UUID.randomUUID();

        listener.onCommentPinned(new CommentPinned(post, comment, commenter, owner, "budi", "nice one"));

        ArgumentCaptor<ActivityEvent> event = ArgumentCaptor.forClass(ActivityEvent.class);
        verify(activityEventPublisher).publish(event.capture());
        assertEquals(NotificationType.COMMENT_PINNED, event.getValue().getType());
        assertEquals(commenter, event.getValue().getRecipientId());
        assertEquals(owner, event.getValue().getActorId());
        assertEquals("budi", event.getValue().getActorUsername());
        assertEquals(post, event.getValue().getPostId());
        assertEquals(comment, event.getValue().getCommentId());
        assertEquals("nice one", event.getValue().getPreview());
    }

    @Test
    void anUnfollowDropsTheFollowRowOfTheFollowedUsersInbox() {
        listener.onUnfollowed(new UserUnfollowed(follower, followed));

        verify(inboxService).removeFollow(followed, follower);
        verifyNoInteractions(activityEventPublisher);
    }

    @Test
    void anUnlikeDropsTheLikeRowOfTheInbox() {
        listener.onUnliked(new PostUnliked(post, follower));

        verify(inboxService).removeLike(post, follower);
        verifyNoInteractions(activityEventPublisher);
    }

    @Test
    void theSendsAreRegistryBackedAndTheInboxRemovalsAreSynchronous() throws NoSuchMethodException {
        // the registry keeps an event until its listener returned: a send that fails is retried, not lost (D33)
        assertNotNull(ActivityNotificationListener.class.getMethod("onFollowed", UserFollowed.class)
                .getAnnotation(ApplicationModuleListener.class));
        assertNotNull(ActivityNotificationListener.class.getMethod("onCommentPinned", CommentPinned.class)
                .getAnnotation(ApplicationModuleListener.class));
        // the removals must commit or roll back with the unfollow and the unlike
        assertNotNull(ActivityNotificationListener.class.getDeclaredMethod("onUnfollowed", UserUnfollowed.class)
                .getAnnotation(EventListener.class));
        assertNotNull(ActivityNotificationListener.class.getDeclaredMethod("onUnliked", PostUnliked.class)
                .getAnnotation(EventListener.class));
    }
}
