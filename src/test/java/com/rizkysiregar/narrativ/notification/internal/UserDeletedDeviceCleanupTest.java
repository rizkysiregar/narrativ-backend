package com.rizkysiregar.narrativ.notification.internal;

import com.rizkysiregar.narrativ.user.events.UserDeleted;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.UUID;

import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class UserDeletedDeviceCleanupTest {

    @Mock
    private UserDeviceService userDeviceService;

    @InjectMocks
    private UserDeletedDeviceCleanup cleanup;

    @Test
    void theDevicesOfADeletedAccountAreRemoved() {
        UUID id = UUID.randomUUID();

        cleanup.onDeleted(new UserDeleted(id));

        verify(userDeviceService).removeAllDevices(id);
    }
}
