package com.rizkysiregar.narrativ.post.internal;

import com.rizkysiregar.narrativ.common.constant.GlobalMessage;
import com.rizkysiregar.narrativ.common.exception.BusinessException;
import com.rizkysiregar.narrativ.post.HardDeletedPost;
import com.rizkysiregar.narrativ.post.MediaType;
import com.rizkysiregar.narrativ.post.ModerationStatus;
import com.rizkysiregar.narrativ.post.entity.PostEntity;
import com.rizkysiregar.narrativ.post.entity.PostMediaEntity;
import com.rizkysiregar.narrativ.storage.FileStorageService;
import com.rizkysiregar.narrativ.user.entity.UserEntity;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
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
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PostCommandsImplTest {

    @Mock
    private PostCrudRepository postCrudRepository;
    @Mock
    private PostMediaRepository postMediaRepository;
    @Mock
    private FileStorageService fileStorageService;

    @InjectMocks
    private PostCommandsImpl commands;

    private final UUID adminId = UUID.randomUUID();

    private PostEntity post() {
        UserEntity author = new UserEntity();
        author.setId(UUID.randomUUID());
        author.setUsername("author");
        return PostEntity.builder().id(UUID.randomUUID()).user(author).caption("a caption")
                .createdAt(LocalDateTime.of(2026, 11, 7, 10, 0)).build();
    }

    private PostMediaEntity media(PostEntity post, int position, String key, MediaType type, String thumbnailKey) {
        return PostMediaEntity.builder().id(UUID.randomUUID()).postId(post.getId()).position(position)
                .mediaKey(key).mediaType(type).thumbnailKey(thumbnailKey).createdAt(LocalDateTime.now()).build();
    }

    private void assertFails(GlobalMessage expected, HttpStatus status, Runnable action) {
        BusinessException exception = assertThrows(BusinessException.class, action::run);
        assertEquals(expected.getMessage(), exception.getMessage());
        assertEquals(status, exception.getHttpStatus());
    }

    // ------------------------------------------------------------ pin

    @Test
    void setPinnedComment_pinsAndUnpinsThePost() {
        PostEntity post = post();
        UUID comment = UUID.randomUUID();
        when(postCrudRepository.findById(post.getId())).thenReturn(Optional.of(post));

        commands.setPinnedComment(post.getId(), comment);
        assertEquals(comment, post.getPinnedCommentId());
        commands.setPinnedComment(post.getId(), null);
        assertNull(post.getPinnedCommentId());

        verify(postCrudRepository, org.mockito.Mockito.times(2)).save(post);
    }

    @Test
    void setPinnedComment_unknownPostIsNotFound() {
        UUID unknown = UUID.randomUUID();
        when(postCrudRepository.findById(unknown)).thenReturn(Optional.empty());

        assertFails(GlobalMessage.NOT_FOUND, HttpStatus.NOT_FOUND, () -> commands.setPinnedComment(unknown, UUID.randomUUID()));

        verify(postCrudRepository, never()).save(any());
    }

    // ------------------------------------------------------------ takedown

    @Test
    void takeDown_hidesThePostAndRemembersWhoAndWhy() {
        PostEntity post = post();
        when(postCrudRepository.findById(post.getId())).thenReturn(Optional.of(post));
        when(postCrudRepository.save(any(PostEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));

        PostEntity saved = commands.takeDown(post.getId(), adminId, "melanggar aturan");

        assertEquals(ModerationStatus.TAKEN_DOWN, saved.getModerationStatus());
        assertEquals("melanggar aturan", saved.getModerationReason());
        assertEquals(adminId, saved.getModeratedBy());
        assertNotNull(saved.getModeratedAt());
        verifyNoInteractions(fileStorageService, postMediaRepository);
    }

    @Test
    void takeDown_rejectsDeletedAlreadyTakenDownAndUnknownPosts() {
        PostEntity deleted = post();
        deleted.setDeleted(true);
        when(postCrudRepository.findById(deleted.getId())).thenReturn(Optional.of(deleted));
        assertFails(GlobalMessage.POST_ALREADY_DELETED, HttpStatus.CONFLICT, () -> commands.takeDown(deleted.getId(), adminId, "r"));

        PostEntity taken = post();
        taken.setModerationStatus(ModerationStatus.TAKEN_DOWN);
        when(postCrudRepository.findById(taken.getId())).thenReturn(Optional.of(taken));
        assertFails(GlobalMessage.CONTENT_ALREADY_TAKEN_DOWN, HttpStatus.CONFLICT, () -> commands.takeDown(taken.getId(), adminId, "r"));

        UUID unknown = UUID.randomUUID();
        when(postCrudRepository.findById(unknown)).thenReturn(Optional.empty());
        assertFails(GlobalMessage.NOT_FOUND, HttpStatus.NOT_FOUND, () -> commands.takeDown(unknown, adminId, "r"));

        verify(postCrudRepository, never()).save(any());
    }

    // ------------------------------------------------------------ restore

    @Test
    void restore_clearsTheModeration() {
        PostEntity post = post();
        post.setModerationStatus(ModerationStatus.TAKEN_DOWN);
        post.setModerationReason("melanggar");
        post.setModeratedBy(adminId);
        post.setModeratedAt(Instant.now());
        when(postCrudRepository.findById(post.getId())).thenReturn(Optional.of(post));
        when(postCrudRepository.save(any(PostEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));

        PostEntity saved = commands.restore(post.getId());

        assertEquals(ModerationStatus.ACTIVE, saved.getModerationStatus());
        assertNull(saved.getModerationReason());
        assertNull(saved.getModeratedBy());
        assertNull(saved.getModeratedAt());
    }

    @Test
    void restore_rejectsNotTakenDownAndTheOnesTheOwnerDeletedMeanwhile() {
        PostEntity active = post();
        when(postCrudRepository.findById(active.getId())).thenReturn(Optional.of(active));
        assertFails(GlobalMessage.CONTENT_NOT_TAKEN_DOWN, HttpStatus.CONFLICT, () -> commands.restore(active.getId()));

        PostEntity deletedAfterTakedown = post();
        deletedAfterTakedown.setModerationStatus(ModerationStatus.TAKEN_DOWN);
        deletedAfterTakedown.setDeleted(true);
        when(postCrudRepository.findById(deletedAfterTakedown.getId())).thenReturn(Optional.of(deletedAfterTakedown));
        assertFails(GlobalMessage.POST_ALREADY_DELETED, HttpStatus.CONFLICT, () -> commands.restore(deletedAfterTakedown.getId()));

        UUID unknown = UUID.randomUUID();
        when(postCrudRepository.findById(unknown)).thenReturn(Optional.empty());
        assertFails(GlobalMessage.NOT_FOUND, HttpStatus.NOT_FOUND, () -> commands.restore(unknown));

        verify(postCrudRepository, never()).save(any());
    }

    // ------------------------------------------------------------ hard delete

    @Test
    void hardDelete_removesTheMediaRowsThenThePostThenTheFilesAndReturnsWhatWasRemoved() {
        PostEntity post = post();
        PostMediaEntity photo = media(post, 0, "media.jpg", MediaType.IMAGE, null);
        PostMediaEntity clip = media(post, 1, "clip.mp4", MediaType.VIDEO, "thumb.jpg");
        when(postCrudRepository.findById(post.getId())).thenReturn(Optional.of(post));
        when(postMediaRepository.findByPostIdOrderByPositionAsc(post.getId())).thenReturn(List.of(photo, clip));

        HardDeletedPost deleted = commands.hardDelete(post.getId());

        assertEquals(post, deleted.post());
        assertEquals(List.of(photo, clip), deleted.media());
        InOrder order = inOrder(postMediaRepository, postCrudRepository, fileStorageService);
        // the media rows reference the post, so they go before it
        order.verify(postMediaRepository).deleteAllByPostId(post.getId());
        order.verify(postCrudRepository).delete(post);
        // the files go only once the change is committed (here there is no transaction, so right away)
        order.verify(fileStorageService).deleteObject("media.jpg");
        order.verify(fileStorageService).deleteObject("clip.mp4");
        order.verify(fileStorageService).deleteObject("thumb.jpg");
    }

    @Test
    void hardDelete_worksOnAPostTheOwnerAlreadyDeletedAndSkipsAMissingThumbnail() {
        PostEntity post = post();
        post.setDeleted(true);
        when(postCrudRepository.findById(post.getId())).thenReturn(Optional.of(post));
        when(postMediaRepository.findByPostIdOrderByPositionAsc(post.getId()))
                .thenReturn(List.of(media(post, 0, "media.jpg", MediaType.IMAGE, null)));

        commands.hardDelete(post.getId());

        verify(postCrudRepository).delete(post);
        verify(fileStorageService).deleteObject("media.jpg");
        verify(fileStorageService, never()).deleteObject("thumb.jpg");
    }

    @Test
    void hardDelete_unknownPostChangesNothing() {
        UUID unknown = UUID.randomUUID();
        when(postCrudRepository.findById(unknown)).thenReturn(Optional.empty());

        assertFails(GlobalMessage.NOT_FOUND, HttpStatus.NOT_FOUND, () -> commands.hardDelete(unknown));

        verifyNoInteractions(postMediaRepository, fileStorageService);
        verify(postCrudRepository, never()).delete(any(PostEntity.class));
    }
}
