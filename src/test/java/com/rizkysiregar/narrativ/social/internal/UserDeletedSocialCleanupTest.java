package com.rizkysiregar.narrativ.social.internal;

import com.rizkysiregar.narrativ.user.events.UserDeleted;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.UUID;

import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class UserDeletedSocialCleanupTest {

    @Mock
    private FollowRepository followRepository;
    @Mock
    private UserBlockRepository userBlockRepository;

    @InjectMocks
    private UserDeletedSocialCleanup cleanup;

    @Test
    void theFollowsAndBlocksOfADeletedAccountGo() {
        UUID id = UUID.randomUUID();

        cleanup.onDeleted(new UserDeleted(id));

        verify(followRepository).deleteAllByUserId(id);
        verify(userBlockRepository).deleteAllByUserId(id);
    }
}
