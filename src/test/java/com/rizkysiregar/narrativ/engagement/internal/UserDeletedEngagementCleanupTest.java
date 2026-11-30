package com.rizkysiregar.narrativ.engagement.internal;

import com.rizkysiregar.narrativ.engagement.EngagementType;
import com.rizkysiregar.narrativ.post.PostAuthorRef;
import com.rizkysiregar.narrativ.user.events.UserDeleted;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.UUID;

import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class UserDeletedEngagementCleanupTest {

    @Mock
    private CommentRepository commentRepository;
    @Mock
    private LikeRepository likeRepository;
    @Mock
    private EngagementOutbox engagementOutbox;

    @InjectMocks
    private UserDeletedEngagementCleanup cleanup;

    private final UUID userId = UUID.fromString("11111111-2222-3333-4444-555555555555");

    @Test
    void theCommentsLoseTheirTextAndTheLikesGo() {
        cleanup.onDeleted(new UserDeleted(userId));

        verify(commentRepository).overwriteContentByUserId(userId, "[deleted]");
        verify(likeRepository).deleteAllByUserId(userId);
    }

    @Test
    void anUnlikeIsRecordedForKafkaForEveryLikeOnSomeoneElsesPostBeforeTheLikesGo() {
        UUID postA = UUID.randomUUID();
        UUID authorA = UUID.randomUUID();
        UUID postB = UUID.randomUUID();
        UUID authorB = UUID.randomUUID();
        when(likeRepository.findPostsLikedOfOthers(userId))
                .thenReturn(List.of(new PostAuthorRef(postA, authorA), new PostAuthorRef(postB, authorB)));

        cleanup.onDeleted(new UserDeleted(userId));

        InOrder order = inOrder(engagementOutbox, likeRepository);
        order.verify(engagementOutbox).record(EngagementType.UNLIKED, postA, authorA, userId);
        order.verify(engagementOutbox).record(EngagementType.UNLIKED, postB, authorB, userId);
        order.verify(likeRepository).deleteAllByUserId(userId);
    }
}
