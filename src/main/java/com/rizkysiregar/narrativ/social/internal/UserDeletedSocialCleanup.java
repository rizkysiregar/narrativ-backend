package com.rizkysiregar.narrativ.social.internal;

import com.rizkysiregar.narrativ.user.events.UserDeleted;
import lombok.RequiredArgsConstructor;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/** Removes the follows and blocks of a deleted account, synchronously in the transaction of the deletion (D4). */
@Component
@RequiredArgsConstructor
class UserDeletedSocialCleanup {

    private final FollowRepository followRepository;
    private final UserBlockRepository userBlockRepository;

    @EventListener
    void onDeleted(UserDeleted event) {
        followRepository.deleteAllByUserId(event.userId());
        userBlockRepository.deleteAllByUserId(event.userId());
    }
}
