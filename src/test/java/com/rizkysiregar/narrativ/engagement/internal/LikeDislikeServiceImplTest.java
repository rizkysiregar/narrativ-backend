package com.rizkysiregar.narrativ.engagement.internal;

import org.springframework.context.ApplicationEventPublisher;
import com.rizkysiregar.narrativ.engagement.events.PostUnliked;
import com.rizkysiregar.narrativ.post.PostQueries;
import org.mockito.InOrder;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.dao.DataIntegrityViolationException;
import org.mockito.Spy;
import java.time.Clock;
import com.rizkysiregar.narrativ.engagement.EngagementType;
import com.rizkysiregar.narrativ.common.exception.BusinessException;
import com.rizkysiregar.narrativ.engagement.events.PostLikedEvent;
import com.rizkysiregar.narrativ.post.entity.PostEntity;
import com.rizkysiregar.narrativ.user.entity.UserEntity;
import com.rizkysiregar.narrativ.social.BlockQueries;
import com.rizkysiregar.narrativ.user.UserQueries;
import com.rizkysiregar.narrativ.common.util.Operation;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;

import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class LikeDislikeServiceImplTest {

    @Mock
    private LikeRepository likeRepository;
    @Mock
    private UserQueries userQueries;
    @Mock
    private PostQueries postQueries;
    @Mock
    private BlockQueries blockQueries;
    @Mock
    private PostLikedEventPublisher postLikedEventPublisher;
    @Mock
    private ApplicationEventPublisher events;
    @Mock
    private EngagementOutbox engagementOutbox;
    // runs the callback right away; the transaction itself belongs to the integration, not to this test
    @Spy
    private TransactionTemplate transactionTemplate = new TransactionTemplate(mock(PlatformTransactionManager.class));

    @Spy
    private Clock clock = Clock.systemDefaultZone();

    @InjectMocks
    private LikeDislikeServiceImpl service;

    private final UUID liker = UUID.randomUUID();
    private final UUID postId = UUID.randomUUID();
    private final UserEntity owner = owner();

    private static UserEntity owner() {
        UserEntity user = new UserEntity();
        user.setId(UUID.randomUUID());
        return user;
    }

    private UserEntity likerEntity() {
        UserEntity user = new UserEntity();
        user.setId(liker);
        user.setUsername("budi");
        return user;
    }

    @Test
    void likeWorksWhenNobodyBlockedAnybody() {
        when(userQueries.findById(liker)).thenReturn(Optional.of(likerEntity()));
        when(postQueries.findInteractableById(postId))
                .thenReturn(Optional.of(PostEntity.builder().id(postId).user(owner).build()));
        when(userQueries.getReferenceById(liker)).thenReturn(new UserEntity());
        when(postQueries.getReferenceById(postId)).thenReturn(PostEntity.builder().build());

        assertEquals(Operation.LIKED, service.likePost(postId, liker));

        verify(likeRepository).saveAndFlush(any());
    }

    @Test
    void aNewLikeTellsThePostOwnerThroughAnEvent() {
        when(userQueries.findById(liker)).thenReturn(Optional.of(likerEntity()));
        when(postQueries.findInteractableById(postId))
                .thenReturn(Optional.of(PostEntity.builder().id(postId).user(owner).build()));
        when(userQueries.getReferenceById(liker)).thenReturn(new UserEntity());
        when(postQueries.getReferenceById(postId)).thenReturn(PostEntity.builder().build());

        service.likePost(postId, liker);

        ArgumentCaptor<PostLikedEvent> event = ArgumentCaptor.forClass(PostLikedEvent.class);
        verify(postLikedEventPublisher).publishPostLiked(event.capture());
        assertEquals(postId, event.getValue().getPostId());
        assertEquals(owner.getId(), event.getValue().getPostOwnerId());
        assertEquals(liker, event.getValue().getLikerId());
        assertEquals("budi", event.getValue().getLikerUsername());
    }

    @Test
    void aNewLikeIsWrittenToTheOutboxForKafka() {
        when(userQueries.findById(liker)).thenReturn(Optional.of(likerEntity()));
        when(postQueries.findInteractableById(postId))
                .thenReturn(Optional.of(PostEntity.builder().id(postId).user(owner).build()));
        when(userQueries.getReferenceById(liker)).thenReturn(new UserEntity());
        when(postQueries.getReferenceById(postId)).thenReturn(PostEntity.builder().build());

        service.likePost(postId, liker);

        // saved and recorded inside the same transaction callback, the author travels with the event
        InOrder order = inOrder(likeRepository, engagementOutbox);
        order.verify(likeRepository).saveAndFlush(any());
        order.verify(engagementOutbox).record(EngagementType.LIKED, postId, owner.getId(), liker);
    }

    @Test
    void aLikeThatLosesTheRaceToADuplicateIsAnsweredAsLikedAndPublishesNothing() {
        when(userQueries.findById(liker)).thenReturn(Optional.of(likerEntity()));
        when(postQueries.findInteractableById(postId))
                .thenReturn(Optional.of(PostEntity.builder().id(postId).user(owner).build()));
        when(userQueries.getReferenceById(liker)).thenReturn(new UserEntity());
        when(postQueries.getReferenceById(postId)).thenReturn(PostEntity.builder().build());
        when(likeRepository.saveAndFlush(any())).thenThrow(new DataIntegrityViolationException("uk_likes_user_post"));

        assertEquals(Operation.LIKED, service.likePost(postId, liker));

        verifyNoInteractions(postLikedEventPublisher);
    }

    @Test
    void likingAPostThatIsAlreadyLikedPublishesNothing() {
        when(userQueries.findById(liker)).thenReturn(Optional.of(likerEntity()));
        when(postQueries.findInteractableById(postId))
                .thenReturn(Optional.of(PostEntity.builder().id(postId).user(owner).build()));
        when(likeRepository.existsByUserIdAndPostId(liker, postId)).thenReturn(true);

        assertEquals(Operation.LIKED, service.likePost(postId, liker));

        verify(likeRepository, never()).saveAndFlush(any());
        verifyNoInteractions(postLikedEventPublisher, engagementOutbox);
    }

    @Test
    void likeOnThePostOfSomeoneBlockedAnswersLikeAMissingPost() {
        when(userQueries.findById(liker)).thenReturn(Optional.of(likerEntity()));
        when(postQueries.findInteractableById(postId))
                .thenReturn(Optional.of(PostEntity.builder().id(postId).user(owner).build()));
        when(blockQueries.existsBetween(liker, owner.getId())).thenReturn(true);

        BusinessException blocked = assertThrows(BusinessException.class, () -> service.likePost(postId, liker));

        when(postQueries.findInteractableById(postId)).thenReturn(Optional.empty());
        BusinessException missing = assertThrows(BusinessException.class, () -> service.likePost(postId, liker));

        // a block must not be told apart from a post that does not exist
        assertEquals(missing.getMessage(), blocked.getMessage());
        assertEquals(HttpStatus.BAD_REQUEST, blocked.getHttpStatus());
        verify(likeRepository, never()).saveAndFlush(any());
    }

    @Test
    void likeFromAnUnknownUserIsRejected() {
        when(userQueries.findById(liker)).thenReturn(Optional.empty());

        assertThrows(BusinessException.class, () -> service.likePost(postId, liker));

        verifyNoInteractions(postLikedEventPublisher);
    }

    @Test
    void unlikeIsAnnouncedSoTheOwnersInboxDropsTheRow() {
        when(likeRepository.deleteDirectly(liker, postId)).thenReturn(1);

        service.dislikePost(postId, liker);

        verify(events).publishEvent(new PostUnliked(postId, liker));
    }

    @Test
    void anUnlikeIsWrittenToTheOutboxForKafka() {
        when(likeRepository.deleteDirectly(liker, postId)).thenReturn(1);
        when(postQueries.findAuthorIdById(postId)).thenReturn(Optional.of(owner.getId()));

        service.dislikePost(postId, liker);

        verify(engagementOutbox).record(EngagementType.UNLIKED, postId, owner.getId(), liker);
    }

    @Test
    void unlikingALikeThatDoesNotExistAnswersLikeTheFirstUnlikeAndRecordsNothing() {
        when(likeRepository.deleteDirectly(liker, postId)).thenReturn(0);

        assertEquals(Operation.DISLIKED, service.dislikePost(postId, liker));

        verifyNoInteractions(engagementOutbox);
        verifyNoInteractions(events);
    }
}
