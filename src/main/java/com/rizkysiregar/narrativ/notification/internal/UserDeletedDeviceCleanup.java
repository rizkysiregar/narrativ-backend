package com.rizkysiregar.narrativ.notification.internal;

import com.rizkysiregar.narrativ.user.events.UserDeleted;
import lombok.RequiredArgsConstructor;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/** Removes the push devices of a deleted account, synchronously in the transaction of the deletion (D4). */
@Component
@RequiredArgsConstructor
class UserDeletedDeviceCleanup {

    private final UserDeviceService userDeviceService;

    @EventListener
    void onDeleted(UserDeleted event) {
        userDeviceService.removeAllDevices(event.userId());
    }
}
