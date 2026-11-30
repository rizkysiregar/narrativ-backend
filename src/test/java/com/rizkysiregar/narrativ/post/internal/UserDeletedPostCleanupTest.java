package com.rizkysiregar.narrativ.post.internal;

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
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class UserDeletedPostCleanupTest {

    @Mock
    private PostCrudRepository postCrudRepository;
    @Mock
    private PostMediaRepository postMediaRepository;
    @Mock
    private MediaCleanupService mediaCleanupService;

    @InjectMocks
    private UserDeletedPostCleanup cleanup;

    private final UUID userId = UUID.fromString("11111111-2222-3333-4444-555555555555");

    @Test
    void theRowsGoFirstThenTheFilesInTheBackground() {
        when(postMediaRepository.findMediaKeysOfLivePosts(userId)).thenReturn(List.of("u/POST_FEED/p.mp4"));
        when(postMediaRepository.findThumbnailKeysOfLivePosts(userId)).thenReturn(List.of("u/POST_FEED/t.jpg"));

        cleanup.onDeleted(new UserDeleted(userId));

        // rows first, then the files: a file left behind is an orphan, not a linked leftover
        InOrder order = inOrder(postMediaRepository, postCrudRepository, mediaCleanupService);
        order.verify(postMediaRepository).deleteAllOfLivePosts(userId);
        order.verify(postCrudRepository).softDeleteAllByUserId(userId);
        order.verify(mediaCleanupService).deleteObjects(List.of("u/POST_FEED/p.mp4", "u/POST_FEED/t.jpg"));
    }

    @Test
    void anAccountWithoutPostsStartsNoFileCleanup() {
        cleanup.onDeleted(new UserDeleted(userId));

        verifyNoInteractions(mediaCleanupService);
        verify(postCrudRepository).softDeleteAllByUserId(userId);
    }
}
