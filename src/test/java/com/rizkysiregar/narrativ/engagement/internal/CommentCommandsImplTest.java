package com.rizkysiregar.narrativ.engagement.internal;

import com.rizkysiregar.narrativ.common.constant.GlobalMessage;
import com.rizkysiregar.narrativ.common.exception.BusinessException;
import com.rizkysiregar.narrativ.engagement.RemovedEngagement;
import com.rizkysiregar.narrativ.engagement.entity.CommentEntity;
import com.rizkysiregar.narrativ.post.ModerationStatus;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CommentCommandsImplTest {

    @Mock
    private CommentRepository commentRepository;
    @Mock
    private LikeRepository likeRepository;

    @InjectMocks
    private CommentCommandsImpl commands;

    private final UUID adminId = UUID.randomUUID();

    private CommentEntity comment() {
        return CommentEntity.builder().id(UUID.randomUUID()).content("rude").build();
    }

    private void assertFails(GlobalMessage expected, HttpStatus status, Runnable action) {
        BusinessException exception = assertThrows(BusinessException.class, action::run);
        assertEquals(expected.getMessage(), exception.getMessage());
        assertEquals(status, exception.getHttpStatus());
    }

    @Test
    void takeDown_hidesTheCommentAndRemembersWhoAndWhy() {
        CommentEntity comment = comment();
        when(commentRepository.findById(comment.getId())).thenReturn(Optional.of(comment));
        when(commentRepository.save(any(CommentEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));

        CommentEntity saved = commands.takeDown(comment.getId(), adminId, "melanggar aturan");

        assertEquals(ModerationStatus.TAKEN_DOWN, saved.getModerationStatus());
        assertEquals("melanggar aturan", saved.getModerationReason());
        assertEquals(adminId, saved.getModeratedBy());
        assertNotNull(saved.getModeratedAt());
    }

    @Test
    void takeDown_rejectsAnAlreadyTakenDownAndAnUnknownComment() {
        CommentEntity taken = comment();
        taken.setModerationStatus(ModerationStatus.TAKEN_DOWN);
        when(commentRepository.findById(taken.getId())).thenReturn(Optional.of(taken));
        assertFails(GlobalMessage.CONTENT_ALREADY_TAKEN_DOWN, HttpStatus.CONFLICT, () -> commands.takeDown(taken.getId(), adminId, "r"));

        UUID unknown = UUID.randomUUID();
        when(commentRepository.findById(unknown)).thenReturn(Optional.empty());
        assertFails(GlobalMessage.NOT_FOUND, HttpStatus.NOT_FOUND, () -> commands.takeDown(unknown, adminId, "r"));

        verify(commentRepository, never()).save(any());
    }

    @Test
    void restore_clearsTheModeration() {
        CommentEntity comment = comment();
        comment.setModerationStatus(ModerationStatus.TAKEN_DOWN);
        comment.setModerationReason("kasar");
        comment.setModeratedBy(adminId);
        comment.setModeratedAt(Instant.now());
        when(commentRepository.findById(comment.getId())).thenReturn(Optional.of(comment));
        when(commentRepository.save(any(CommentEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));

        CommentEntity saved = commands.restore(comment.getId());

        assertEquals(ModerationStatus.ACTIVE, saved.getModerationStatus());
        assertNull(saved.getModerationReason());
        assertNull(saved.getModeratedBy());
        assertNull(saved.getModeratedAt());
    }

    @Test
    void restore_rejectsACommentThatIsNotTakenDownAndAnUnknownOne() {
        CommentEntity active = comment();
        when(commentRepository.findById(active.getId())).thenReturn(Optional.of(active));
        assertFails(GlobalMessage.CONTENT_NOT_TAKEN_DOWN, HttpStatus.CONFLICT, () -> commands.restore(active.getId()));

        UUID unknown = UUID.randomUUID();
        when(commentRepository.findById(unknown)).thenReturn(Optional.empty());
        assertFails(GlobalMessage.NOT_FOUND, HttpStatus.NOT_FOUND, () -> commands.restore(unknown));

        verify(commentRepository, never()).save(any());
    }

    @Test
    void deleteAllOfPost_removesTheLikesBeforeTheCommentsAndCountsBoth() {
        UUID postId = UUID.randomUUID();
        when(likeRepository.deleteAllByPostId(postId)).thenReturn(3);
        when(commentRepository.deleteAllByPostId(postId)).thenReturn(2);

        RemovedEngagement removed = commands.deleteAllOfPost(postId);

        assertEquals(new RemovedEngagement(3, 2), removed);
        InOrder order = inOrder(likeRepository, commentRepository);
        order.verify(likeRepository).deleteAllByPostId(postId);
        order.verify(commentRepository).deleteAllByPostId(postId);
    }
}
