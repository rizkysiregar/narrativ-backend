package com.rizkysiregar.narrativ.notification.internal;

import com.rizkysiregar.narrativ.notification.internal.UserDeviceEntity;
import com.rizkysiregar.narrativ.notification.internal.BroadcastAudience;
import com.rizkysiregar.narrativ.notification.internal.BroadcastStatus;
import com.rizkysiregar.narrativ.notification.internal.UserDeviceRepository;
import com.rizkysiregar.narrativ.notification.FirebaseNotificationService;
import com.rizkysiregar.narrativ.notification.FirebaseNotificationService.DeliveryResult;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.UUID;

/**
 * Sends one push to every device of an audience: the active devices of active users, read a page at a time (keyset
 * on the device id, so memory stays flat and a device registered meanwhile is not a problem) and pushed through
 * FCM one token at a time. Runs outside a database transaction: a slow FCM must not hold a connection.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class BroadcastDispatcher {

    static final int PAGE_SIZE = 200;
    private static final UUID FIRST = new UUID(0L, 0L);

    private final UserDeviceRepository deviceRepository;
    private final FirebaseNotificationService notificationService;

    public Outcome dispatch(BroadcastAudience audience, String title, String body) {
        int sent = 0;
        int invalidated = 0;
        int failed = 0;
        UUID after = FIRST;
        while (true) {
            List<UserDeviceEntity> page = deviceRepository.findBroadcastPage(after, audience.platforms(), PageRequest.of(0, PAGE_SIZE));
            if (page.isEmpty()) {
                break;
            }
            DeliveryResult result = notificationService.sendToDevices(page, title, body);
            sent += result.sent();
            invalidated += result.invalidated();
            failed += result.failed();
            after = page.get(page.size() - 1).getId();
            if (page.size() < PAGE_SIZE) {
                break;
            }
        }
        log.info("BROADCAST.DISPATCHED audience={} sent={} invalidated={} failed={}", audience, sent, invalidated, failed);
        return new Outcome(sent, invalidated, failed);
    }

    /** What happened to the devices of one broadcast. Dead tokens are not failures: they are retired. */
    public record Outcome(int sent, int invalidated, int failed) {

        public BroadcastStatus status() {
            if (failed == 0) {
                return BroadcastStatus.SENT;
            }
            return sent > 0 || invalidated > 0 ? BroadcastStatus.PARTIAL : BroadcastStatus.FAILED;
        }
    }
}
