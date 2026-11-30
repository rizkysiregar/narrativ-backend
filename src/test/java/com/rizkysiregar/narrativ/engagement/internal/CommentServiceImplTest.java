package com.rizkysiregar.narrativ.engagement.internal;

import com.rizkysiregar.narrativ.user.ProfileImageUrlResolver;
import com.rizkysiregar.narrativ.engagement.internal.EngagementOutbox;
import com.rizkysiregar.narrativ.engagement.EngagementType;
import com.rizkysiregar.narrativ.notification.internal.ActivityEvent;
import com.rizkysiregar.narrativ.notification.internal.ActivityEventPublisher;
import com.rizkysiregar.narrativ.notification.internal.NotificationType;
import com.rizkysiregar.narrativ.social.internal.UserBlockRepository;
import com.rizkysiregar.narrativ.engagement.entity.CommentEntity;
import com.rizkysiregar.narrativ.engagement.events.CommentRepliedEvent;
import com.rizkysiregar.narrativ.engagement.internal.CommentEventPublisher;
import com.rizkysiregar.narrativ.post.entity.PostEntity;
import com.rizkysiregar.narrativ.user.entity.UserEntity;
import com.rizkysiregar.narrativ.post.ModerationStatus;
import com.rizkysiregar.narrativ.engagement.internal.CommentResponse;
import com.rizkysiregar.narrativ.common.web.PaginatedResponse;
import com.rizkysiregar.narrativ.engagement.internal.CommentRepository;
import com.rizkysiregar.narrativ.post.internal.PostCrudRepository;
import com.rizkysiregar.narrativ.user.internal.UserRepository;
import com.rizkysiregar.narrativ.engagement.internal.CommentServiceImpl;
import com.rizkysiregar.narrativ.common.exception.BusinessException;
import com.rizkysiregar.narrativ.common.util.Operation;
import jakarta.persistence.EntityNotFoundException;
import org.springframework.http.HttpStatus;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CommentServiceImplTest {

    @Mock
    private CommentRepository commentRepository;
    @Mock
    private UserBlockRepository userBlockRepository;
    @Mock
    private PostCrudRepository postCrudRepository;
    @Mock
    private UserRepository userRepository;

    @Mock
    private CommentEventPublisher commentEventPublisher;
    @Mock
    private ProfileImageUrlResolver profileImageUrlResolver;
    @Mock
    private ActivityEventPublisher activityEventPublisher;
    @Mock
    private EngagementOutbox engagementOutbox;

    @InjectMocks
    private CommentServiceImpl commentService;

    private CommentResponse takenDownComment(UUID authorId) {
        return new CommentResponse(UUID.randomUUID(), authorId, "author", null, "rude text",
                ModerationStatus.TAKEN_DOWN, "kata kasar", Instant.now(), null, null, null, null, 0L);
    }

    @Test
    void getComment_hidesTheTextOfATakenDownCommentFromOtherUsersButNotFromItsAuthor() {
        UUID postId = UUID.randomUUID();
        UUID authorId = UUID.randomUUID();
        when(postCrudRepository.findInteractableById(postId)).thenReturn(Optional.of(PostEntity.builder()
                .id(postId).user(user("owner")).build()));
        when(commentRepository.findTopLevelCommentResponses(any(), any(), any(Pageable.class))).thenAnswer(invocation ->
                new PageImpl<>(List.of(takenDownComment(authorId)), PageRequest.of(0, 10), 1));

        PaginatedResponse<CommentResponse> asStranger = commentService.getComment(postId, 0, 10, UUID.randomUUID());
        PaginatedResponse<CommentResponse> asAuthor = commentService.getComment(postId, 0, 10, authorId);

        assertNull(asStranger.getContent().get(0).getCommentContent());
        assertNull(asStranger.getContent().get(0).getTakedownReason());
        assertEquals("rude text", asAuthor.getContent().get(0).getCommentContent());
        assertEquals("kata kasar", asAuthor.getContent().get(0).getTakedownReason());
    }

    @Test
    void getComment_ofATakenDownOrHiddenPostIsNotFound() {
        UUID postId = UUID.randomUUID();
        when(postCrudRepository.findInteractableById(postId)).thenReturn(Optional.empty());

        assertThrows(EntityNotFoundException.class, () -> commentService.getComment(postId, 0, 10, UUID.randomUUID()));
    }

    @Test
    void getReplies_returnsProjectionsNotEntitiesAndAppliesTheSameRule() {
        UUID parentId = UUID.randomUUID();
        UUID authorId = UUID.randomUUID();
        when(commentRepository.findReplyResponses(eq(parentId), any())).thenAnswer(invocation -> List.of(takenDownComment(authorId)));

        List<CommentResponse> asStranger = commentService.getReplies(parentId, UUID.randomUUID());

        assertEquals(1, asStranger.size());
        assertNull(asStranger.get(0).getCommentContent());
    }

    @Test
    void addComment_cannotReplyToATakenDownComment() {
        UUID postId = UUID.randomUUID();
        UUID parentId = UUID.randomUUID();
        when(postCrudRepository.findInteractableById(postId)).thenReturn(Optional.of(PostEntity.builder().id(postId).user(user("owner")).build()));
        when(commentRepository.findById(parentId)).thenReturn(Optional.of(
                CommentEntity.builder().id(parentId).moderationStatus(ModerationStatus.TAKEN_DOWN).build()));

        assertThrows(EntityNotFoundException.class,
                () -> commentService.addComment(postId, UUID.randomUUID(), "reply", parentId));

        verify(commentRepository, never()).save(any());
    }

    @Test
    void addComment_onATakenDownPostIsNotFound() {
        UUID postId = UUID.randomUUID();
        when(postCrudRepository.findInteractableById(postId)).thenReturn(Optional.empty());

        assertThrows(EntityNotFoundException.class,
                () -> commentService.addComment(postId, UUID.randomUUID(), "hi", null));
    }

    private UserEntity user(String username) {
        UserEntity user = new UserEntity();
        user.setId(UUID.randomUUID());
        user.setUsername(username);
        return user;
    }

    private CommentEntity comment(PostEntity post, UserEntity author, CommentEntity parent) {
        return CommentEntity.builder().id(UUID.randomUUID()).post(post).user(author).parent(parent).build();
    }

    private CommentEntity savedComment() {
        ArgumentCaptor<CommentEntity> saved = ArgumentCaptor.forClass(CommentEntity.class);
        verify(commentRepository).save(saved.capture());
        return saved.getValue();
    }

    @Test
    void addComment_replyToATopLevelCommentPointsParentAndReplyToAtIt() {
        PostEntity post = PostEntity.builder().id(UUID.randomUUID()).user(user("owner")).build();
        UserEntity author = user("ani");
        UserEntity replier = user("budi");
        CommentEntity root = comment(post, author, null);
        when(postCrudRepository.findInteractableById(post.getId())).thenReturn(Optional.of(post));
        when(commentRepository.findById(root.getId())).thenReturn(Optional.of(root));
        when(userRepository.findById(replier.getId())).thenReturn(Optional.of(replier));

        commentService.addComment(post.getId(), replier.getId(), "setuju", root.getId());

        CommentEntity saved = savedComment();
        assertSame(root, saved.getParent());
        assertSame(root, saved.getReplyTo());
    }

    @Test
    void addComment_replyToAReplyStaysOneLevelDeepAndTagsTheAnsweredComment() {
        PostEntity post = PostEntity.builder().id(UUID.randomUUID()).user(user("owner")).build();
        UserEntity ani = user("ani");
        UserEntity budi = user("budi");
        UserEntity citra = user("citra");
        CommentEntity root = comment(post, ani, null);
        CommentEntity replyOfBudi = comment(post, budi, root);
        when(postCrudRepository.findInteractableById(post.getId())).thenReturn(Optional.of(post));
        when(commentRepository.findById(replyOfBudi.getId())).thenReturn(Optional.of(replyOfBudi));
        when(userRepository.findById(citra.getId())).thenReturn(Optional.of(citra));

        commentService.addComment(post.getId(), citra.getId(), "kok bisa?", replyOfBudi.getId());

        CommentEntity saved = savedComment();
        assertSame(root, saved.getParent());
        assertSame(replyOfBudi, saved.getReplyTo());

        ArgumentCaptor<CommentRepliedEvent> event = ArgumentCaptor.forClass(CommentRepliedEvent.class);
        verify(commentEventPublisher).publishCommentReplied(event.capture());
        assertEquals(budi.getId(), event.getValue().getRecipientId());
        assertEquals(post.getUser().getId(), event.getValue().getPostOwnerId());
        assertEquals("citra", event.getValue().getReplierUsername());
    }

    @Test
    void addComment_replyingToYourOwnCommentOnSomeoneElsesPostOnlyTellsThePostOwner() {
        UserEntity owner = user("owner");
        PostEntity post = PostEntity.builder().id(UUID.randomUUID()).user(owner).build();
        UserEntity ani = user("ani");
        CommentEntity root = comment(post, ani, null);
        when(postCrudRepository.findInteractableById(post.getId())).thenReturn(Optional.of(post));
        when(commentRepository.findById(root.getId())).thenReturn(Optional.of(root));
        when(userRepository.findById(ani.getId())).thenReturn(Optional.of(ani));

        commentService.addComment(post.getId(), ani.getId(), "tambahan", root.getId());

        ArgumentCaptor<CommentRepliedEvent> event = ArgumentCaptor.forClass(CommentRepliedEvent.class);
        verify(commentEventPublisher).publishCommentReplied(event.capture());
        assertNull(event.getValue().getRecipientId());
        assertEquals(owner.getId(), event.getValue().getPostOwnerId());
    }

    @Test
    void addComment_topLevelCommentTellsThePostOwner() {
        UserEntity owner = user("owner");
        PostEntity post = PostEntity.builder().id(UUID.randomUUID()).user(owner).build();
        UserEntity ani = user("ani");
        when(postCrudRepository.findInteractableById(post.getId())).thenReturn(Optional.of(post));
        when(userRepository.findById(ani.getId())).thenReturn(Optional.of(ani));

        commentService.addComment(post.getId(), ani.getId(), "halo", null);

        ArgumentCaptor<CommentRepliedEvent> event = ArgumentCaptor.forClass(CommentRepliedEvent.class);
        verify(commentEventPublisher).publishCommentReplied(event.capture());
        assertNull(event.getValue().getRecipientId());
        assertEquals(owner.getId(), event.getValue().getPostOwnerId());
        assertEquals(ani.getId(), event.getValue().getReplierId());
    }

    @Test
    void addComment_isWrittenToTheOutboxWithThePostAuthorForKafka() {
        UserEntity owner = user("owner");
        PostEntity post = PostEntity.builder().id(UUID.randomUUID()).user(owner).build();
        UserEntity ani = user("ani");
        when(postCrudRepository.findInteractableById(post.getId())).thenReturn(Optional.of(post));
        when(userRepository.findById(ani.getId())).thenReturn(Optional.of(ani));

        commentService.addComment(post.getId(), ani.getId(), "halo", null);

        verify(engagementOutbox).record(EngagementType.COMMENTED, post.getId(), owner.getId(), ani.getId());
    }

    @Test
    void addComment_ownerCommentingOnTheirOwnPostDoesNotNotifyAnyone() {
        UserEntity owner = user("owner");
        PostEntity post = PostEntity.builder().id(UUID.randomUUID()).user(owner).build();
        when(postCrudRepository.findInteractableById(post.getId())).thenReturn(Optional.of(post));
        when(userRepository.findById(owner.getId())).thenReturn(Optional.of(owner));

        commentService.addComment(post.getId(), owner.getId(), "update", null);

        verifyNoInteractions(commentEventPublisher);
    }

    @Test
    void addComment_cannotReplyToACommentOfAnotherPost() {
        PostEntity post = PostEntity.builder().id(UUID.randomUUID()).user(user("owner")).build();
        PostEntity otherPost = PostEntity.builder().id(UUID.randomUUID()).user(user("owner")).build();
        CommentEntity foreign = comment(otherPost, user("ani"), null);
        when(postCrudRepository.findInteractableById(post.getId())).thenReturn(Optional.of(post));
        when(commentRepository.findById(foreign.getId())).thenReturn(Optional.of(foreign));

        assertThrows(EntityNotFoundException.class,
                () -> commentService.addComment(post.getId(), UUID.randomUUID(), "reply", foreign.getId()));

        verify(commentRepository, never()).save(any());
    }

    @Test
    void getComment_flagsWhoMayDeleteEachComment() {
        UUID postId = UUID.randomUUID();
        UUID postOwnerId = UUID.randomUUID();
        UUID authorId = UUID.randomUUID();
        UserEntity postOwner = user("owner");
        postOwner.setId(postOwnerId);
        when(postCrudRepository.findInteractableById(postId)).thenReturn(Optional.of(PostEntity.builder()
                .id(postId).user(postOwner).build()));
        when(commentRepository.findTopLevelCommentResponses(any(), any(), any(Pageable.class))).thenAnswer(invocation ->
                new PageImpl<>(List.of(takenDownComment(authorId)), PageRequest.of(0, 10), 1));

        assertEquals(true, commentService.getComment(postId, 0, 10, authorId).getContent().get(0).isCanDelete());
        assertEquals(true, commentService.getComment(postId, 0, 10, postOwnerId).getContent().get(0).isCanDelete());
        assertEquals(false, commentService.getComment(postId, 0, 10, UUID.randomUUID()).getContent().get(0).isCanDelete());
    }

    @Test
    void deleteComment_authorCanDeleteTheirReplyAndTagsOfAnswersToItAreCleared() {
        UserEntity postOwner = user("owner");
        UserEntity author = user("ani");
        PostEntity post = PostEntity.builder().id(UUID.randomUUID()).user(postOwner).build();
        CommentEntity root = comment(post, postOwner, null);
        CommentEntity reply = comment(post, author, root);
        when(commentRepository.findById(reply.getId())).thenReturn(Optional.of(reply));

        assertEquals(Operation.DELETED, commentService.deleteComment(reply.getId(), author.getId()));

        verify(commentRepository).clearReplyTo(reply.getId());
        verify(commentRepository, never()).deleteAllByParentId(any());
        verify(commentRepository).delete(reply);
        // one comment less in post_stats, whose engagement is the reply author's
        verify(engagementOutbox).record(EngagementType.COMMENT_DELETED, post.getId(), postOwner.getId(), author.getId());
        verifyNoMoreInteractions(engagementOutbox);
    }

    @Test
    void deleteComment_aTopLevelCommentRecordsOneDeletionForItselfAndOneForEachReply() {
        UserEntity postOwner = user("owner");
        UserEntity author = user("ani");
        UserEntity replier1 = user("budi");
        UserEntity replier2 = user("citra");
        PostEntity post = PostEntity.builder().id(UUID.randomUUID()).user(postOwner).build();
        CommentEntity root = comment(post, author, null);
        when(commentRepository.findById(root.getId())).thenReturn(Optional.of(root));
        when(commentRepository.findReplyAuthorIds(root.getId())).thenReturn(List.of(replier1.getId(), replier2.getId()));

        commentService.deleteComment(root.getId(), author.getId());

        verify(engagementOutbox).record(EngagementType.COMMENT_DELETED, post.getId(), postOwner.getId(), author.getId());
        verify(engagementOutbox).record(EngagementType.COMMENT_DELETED, post.getId(), postOwner.getId(), replier1.getId());
        verify(engagementOutbox).record(EngagementType.COMMENT_DELETED, post.getId(), postOwner.getId(), replier2.getId());
        verifyNoMoreInteractions(engagementOutbox);
    }

    @Test
    void deleteComment_postOwnerCanDeleteAnyCommentAndItsRepliesGoWithIt() {
        UserEntity postOwner = user("owner");
        UserEntity author = user("ani");
        PostEntity post = PostEntity.builder().id(UUID.randomUUID()).user(postOwner).build();
        CommentEntity root = comment(post, author, null);
        when(commentRepository.findById(root.getId())).thenReturn(Optional.of(root));

        assertEquals(Operation.DELETED, commentService.deleteComment(root.getId(), postOwner.getId()));

        verify(commentRepository).deleteAllByParentId(root.getId());
        verify(commentRepository).delete(root);
    }

    @Test
    void deleteComment_anotherUserIsForbidden() {
        UserEntity postOwner = user("owner");
        UserEntity author = user("ani");
        PostEntity post = PostEntity.builder().id(UUID.randomUUID()).user(postOwner).build();
        CommentEntity root = comment(post, author, null);
        when(commentRepository.findById(root.getId())).thenReturn(Optional.of(root));

        BusinessException e = assertThrows(BusinessException.class,
                () -> commentService.deleteComment(root.getId(), UUID.randomUUID()));

        assertEquals(HttpStatus.FORBIDDEN, e.getHttpStatus());
        verify(commentRepository, never()).delete(any(CommentEntity.class));
    }

    @Test
    void deleteComment_unknownCommentIsNotFound() {
        UUID id = UUID.randomUUID();
        when(commentRepository.findById(id)).thenReturn(Optional.empty());

        assertThrows(EntityNotFoundException.class, () -> commentService.deleteComment(id, UUID.randomUUID()));
    }

    @Test
    void getComment_rejectsAPageOrSizeOutsideTheLimitsWithoutTouchingTheDatabase() {
        UUID postId = UUID.randomUUID();
        UUID viewerId = UUID.randomUUID();

        assertBadRequest(() -> commentService.getComment(postId, -1, 10, viewerId));
        assertBadRequest(() -> commentService.getComment(postId, 0, 0, viewerId));
        assertBadRequest(() -> commentService.getComment(postId, 0, 51, viewerId));
        verifyNoInteractions(postCrudRepository, commentRepository);
    }

    @Test
    void getRepliesPage_rejectsAPageOrSizeOutsideTheLimitsWithoutTouchingTheDatabase() {
        UUID commentId = UUID.randomUUID();
        UUID viewerId = UUID.randomUUID();

        assertBadRequest(() -> commentService.getRepliesPage(commentId, -1, 10, viewerId));
        assertBadRequest(() -> commentService.getRepliesPage(commentId, 0, 51, viewerId));
        verifyNoInteractions(commentRepository);
    }

    @Test
    void addComment_rejectsABlankOrMissingText() {
        UUID postId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();

        assertBadRequest(() -> commentService.addComment(postId, userId, null, null));
        assertBadRequest(() -> commentService.addComment(postId, userId, "   ", null));
        verifyNoInteractions(commentRepository);
    }

    @Test
    void addComment_savesTheTextWithoutSurroundingSpaces() {
        PostEntity post = PostEntity.builder().id(UUID.randomUUID()).user(user("owner")).build();
        UserEntity ani = user("ani");
        when(postCrudRepository.findInteractableById(post.getId())).thenReturn(Optional.of(post));
        when(userRepository.findById(ani.getId())).thenReturn(Optional.of(ani));

        commentService.addComment(post.getId(), ani.getId(), "  halo  ", null);

        assertEquals("halo", savedComment().getContent());
    }

    private void assertBadRequest(org.junit.jupiter.api.function.Executable call) {
        BusinessException error = assertThrows(BusinessException.class, call);
        assertEquals(HttpStatus.BAD_REQUEST, error.getHttpStatus());
    }

    @Test
    void addComment_onThePostOfSomeoneBlockedIsNotFound() {
        UserEntity owner = user("owner");
        PostEntity post = PostEntity.builder().id(UUID.randomUUID()).user(owner).build();
        UUID commenter = UUID.randomUUID();
        when(postCrudRepository.findInteractableById(post.getId())).thenReturn(Optional.of(post));
        when(userBlockRepository.existsBetween(commenter, owner.getId())).thenReturn(true);

        assertThrows(EntityNotFoundException.class, () -> commentService.addComment(post.getId(), commenter, "hi", null));

        verify(commentRepository, never()).save(any());
        verifyNoInteractions(commentEventPublisher);
    }

    @Test
    void addComment_replyToSomeoneBlockedIsNotFoundAndNobodyIsNotified() {
        UserEntity owner = user("owner");
        PostEntity post = PostEntity.builder().id(UUID.randomUUID()).user(owner).build();
        UserEntity blockedAuthor = user("ani");
        CommentEntity root = comment(post, blockedAuthor, null);
        UUID replier = UUID.randomUUID();
        when(postCrudRepository.findInteractableById(post.getId())).thenReturn(Optional.of(post));
        when(commentRepository.findById(root.getId())).thenReturn(Optional.of(root));
        when(userBlockRepository.existsBetween(replier, owner.getId())).thenReturn(false);
        when(userBlockRepository.existsBetween(replier, blockedAuthor.getId())).thenReturn(true);

        assertThrows(EntityNotFoundException.class,
                () -> commentService.addComment(post.getId(), replier, "setuju", root.getId()));

        verify(commentRepository, never()).save(any());
        verifyNoInteractions(commentEventPublisher);
    }

    @Test
    void addComment_savesAQuoteThatIsInTheCaption() {
        PostEntity post = PostEntity.builder().id(UUID.randomUUID()).user(user("owner"))
                .caption("Hari itu hujan turun pelan sekali.").build();
        UserEntity ani = user("ani");
        when(postCrudRepository.findInteractableById(post.getId())).thenReturn(Optional.of(post));
        when(userRepository.findById(ani.getId())).thenReturn(Optional.of(ani));

        commentService.addComment(post.getId(), ani.getId(), "indah", null, "  hujan turun pelan ");

        assertEquals("hujan turun pelan", savedComment().getQuoteText());
    }

    @Test
    void addComment_rejectsAQuoteThatIsNotInTheCaption() {
        PostEntity post = PostEntity.builder().id(UUID.randomUUID()).user(user("owner"))
                .caption("Hari itu hujan turun pelan sekali.").build();
        when(postCrudRepository.findInteractableById(post.getId())).thenReturn(Optional.of(post));

        assertBadRequest(() -> commentService.addComment(post.getId(), UUID.randomUUID(), "indah", null, "salju turun"));
        verify(commentRepository, never()).save(any());
    }

    @Test
    void addComment_rejectsAQuoteOnAReply() {
        assertBadRequest(() -> commentService.addComment(UUID.randomUUID(), UUID.randomUUID(), "indah",
                UUID.randomUUID(), "hujan"));
        verifyNoInteractions(commentRepository);
    }

    @Test
    void pinComment_pinsATopLevelCommentOfTheAuthorsOwnPost() {
        UserEntity owner = user("owner");
        PostEntity post = PostEntity.builder().id(UUID.randomUUID()).user(owner).build();
        CommentEntity root = comment(post, user("ani"), null);
        when(postCrudRepository.findInteractableById(post.getId())).thenReturn(Optional.of(post));
        when(commentRepository.findById(root.getId())).thenReturn(Optional.of(root));

        commentService.pinComment(post.getId(), root.getId(), owner.getId());

        assertEquals(root.getId(), post.getPinnedCommentId());
        verify(postCrudRepository).save(post);
        ArgumentCaptor<ActivityEvent> event = ArgumentCaptor.forClass(ActivityEvent.class);
        verify(activityEventPublisher).publish(event.capture());
        assertEquals(NotificationType.COMMENT_PINNED, event.getValue().getType());
        assertEquals(root.getUser().getId(), event.getValue().getRecipientId());
        assertEquals(owner.getId(), event.getValue().getActorId());
        assertEquals(root.getId(), event.getValue().getCommentId());
    }

    @Test
    void pinComment_ofTheAuthorsOwnCommentTellsNobody() {
        UserEntity owner = user("owner");
        PostEntity post = PostEntity.builder().id(UUID.randomUUID()).user(owner).build();
        CommentEntity own = comment(post, owner, null);
        when(postCrudRepository.findInteractableById(post.getId())).thenReturn(Optional.of(post));
        when(commentRepository.findById(own.getId())).thenReturn(Optional.of(own));

        commentService.pinComment(post.getId(), own.getId(), owner.getId());

        verifyNoInteractions(activityEventPublisher);
    }

    @Test
    void pinComment_isForbiddenForSomeoneElse() {
        PostEntity post = PostEntity.builder().id(UUID.randomUUID()).user(user("owner")).build();
        when(postCrudRepository.findInteractableById(post.getId())).thenReturn(Optional.of(post));

        BusinessException error = assertThrows(BusinessException.class,
                () -> commentService.pinComment(post.getId(), UUID.randomUUID(), UUID.randomUUID()));

        assertEquals(HttpStatus.FORBIDDEN, error.getHttpStatus());
        verify(postCrudRepository, never()).save(any());
    }

    @Test
    void pinComment_rejectsAReplyAndATakenDownComment() {
        UserEntity owner = user("owner");
        PostEntity post = PostEntity.builder().id(UUID.randomUUID()).user(owner).build();
        CommentEntity root = comment(post, user("ani"), null);
        CommentEntity reply = comment(post, user("budi"), root);
        CommentEntity takenDown = comment(post, user("citra"), null);
        takenDown.setModerationStatus(ModerationStatus.TAKEN_DOWN);
        when(postCrudRepository.findInteractableById(post.getId())).thenReturn(Optional.of(post));
        when(commentRepository.findById(reply.getId())).thenReturn(Optional.of(reply));
        when(commentRepository.findById(takenDown.getId())).thenReturn(Optional.of(takenDown));

        assertBadRequest(() -> commentService.pinComment(post.getId(), reply.getId(), owner.getId()));
        assertBadRequest(() -> commentService.pinComment(post.getId(), takenDown.getId(), owner.getId()));
        assertNull(post.getPinnedCommentId());
    }

    @Test
    void unpinComment_clearsThePin() {
        UserEntity owner = user("owner");
        PostEntity post = PostEntity.builder().id(UUID.randomUUID()).user(owner).pinnedCommentId(UUID.randomUUID()).build();
        when(postCrudRepository.findInteractableById(post.getId())).thenReturn(Optional.of(post));

        commentService.unpinComment(post.getId(), owner.getId());

        assertNull(post.getPinnedCommentId());
    }
}
