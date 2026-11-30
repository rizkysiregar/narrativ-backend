package com.rizkysiregar.narrativ.engagement.internal;

import com.rizkysiregar.narrativ.engagement.internal.EngagementEvent;
import com.rizkysiregar.narrativ.engagement.EngagementType;
import com.rizkysiregar.narrativ.engagement.internal.PostStatsRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;

@ExtendWith(MockitoExtension.class)
class PostStatsProjectorTest {

    @Mock
    private PostStatsRepository statsRepository;

    @InjectMocks
    private PostStatsProjector projector;

    private final UUID postId = UUID.randomUUID();
    private final UUID authorId = UUID.randomUUID();
    private final UUID otherUser = UUID.randomUUID();

    private EngagementEvent event(EngagementType type, UUID actor) {
        return new EngagementEvent(UUID.randomUUID(), type, postId, authorId, actor, Instant.now());
    }

    @ParameterizedTest
    @CsvSource({
            "LIKED,           1, 0, 0",
            "UNLIKED,        -1, 0, 0",
            "COMMENTED,       0, 1, 0",
            "COMMENT_DELETED, 0,-1, 0",
            "REPORTED,        0, 0, 1",
            "REPORT_CLOSED,   0, 0,-1"
    })
    void eachTypeMovesItsOwnCounterByOne(EngagementType type, long likes, long comments, long reports) {
        EngagementEvent event = event(type, otherUser);
        when(statsRepository.markEventProcessed(event.eventId())).thenReturn(1);

        assertTrue(projector.apply(event));

        verify(statsRepository).applyDelta(postId, likes, comments, reports);
    }

    @ParameterizedTest
    @CsvSource({"LIKED", "UNLIKED", "COMMENTED", "COMMENT_DELETED"})
    void theAuthorsOwnLikesAndCommentsDoNotCount(EngagementType type) {
        EngagementEvent event = event(type, authorId);
        when(statsRepository.markEventProcessed(event.eventId())).thenReturn(1);

        assertTrue(projector.apply(event));

        // still remembered as processed, but no counter moves: nobody lifts their own post
        verify(statsRepository, never()).applyDelta(any(), anyLong(), anyLong(), anyLong());
    }

    @Test
    void aReportCountsEvenWhenTheAdminWhoClosedItIsTheAuthor() {
        // report events carry the reporter or the admin as actor; the author rule belongs to likes and comments only
        EngagementEvent event = event(EngagementType.REPORT_CLOSED, authorId);
        when(statsRepository.markEventProcessed(event.eventId())).thenReturn(1);

        projector.apply(event);

        verify(statsRepository).applyDelta(postId, 0, 0, -1);
    }

    @Test
    void anEventSeenBeforeIsSkippedAndChangesNothing() {
        EngagementEvent event = event(EngagementType.LIKED, otherUser);
        when(statsRepository.markEventProcessed(event.eventId())).thenReturn(0);

        assertFalse(projector.apply(event));

        verify(statsRepository).markEventProcessed(event.eventId());
        verifyNoMoreInteractions(statsRepository);
    }

    @Test
    void anIncompleteEventIsAPermanentFailureThatTouchesNothing() {
        EngagementEvent noPost = new EngagementEvent(UUID.randomUUID(), EngagementType.LIKED, null, authorId,
                otherUser, Instant.now());
        EngagementEvent noType = new EngagementEvent(UUID.randomUUID(), null, postId, authorId, otherUser, Instant.now());

        assertThrows(IllegalArgumentException.class, () -> projector.apply(noPost));
        assertThrows(IllegalArgumentException.class, () -> projector.apply(noType));
        assertThrows(IllegalArgumentException.class, () -> projector.apply(null));

        verifyNoMoreInteractions(statsRepository);
    }
}
