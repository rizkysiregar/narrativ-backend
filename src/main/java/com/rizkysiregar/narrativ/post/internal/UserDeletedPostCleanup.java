package com.rizkysiregar.narrativ.post.internal;

import com.rizkysiregar.narrativ.common.util.AfterCommit;
import com.rizkysiregar.narrativ.user.events.UserDeleted;
import lombok.RequiredArgsConstructor;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Deletes every post of a user whose account was deleted, in a few statements however many there are (synchronous, in
 * the transaction of the deletion; D4). The files go afterwards in the background: the rows that point at them are
 * already gone, so a file that is not removed is an orphan that the cleanup job finds, never a leftover that stays
 * linked to the account.
 */
@Component
@RequiredArgsConstructor
class UserDeletedPostCleanup {

    private final PostCrudRepository postCrudRepository;
    private final PostMediaRepository postMediaRepository;
    private final MediaCleanupService mediaCleanupService;

    @EventListener
    void onDeleted(UserDeleted event) {
        UUID userId = event.userId();
        List<String> keys = new ArrayList<>(postMediaRepository.findMediaKeysOfLivePosts(userId));
        keys.addAll(postMediaRepository.findThumbnailKeysOfLivePosts(userId));

        postMediaRepository.deleteAllOfLivePosts(userId);
        postCrudRepository.softDeleteAllByUserId(userId);

        if (!keys.isEmpty()) {
            AfterCommit.run("delete media of account " + userId, () -> mediaCleanupService.deleteObjects(keys));
        }
    }
}
