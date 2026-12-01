package com.rizkysiregar.narrativ.notification.internal;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class NotificationRetentionJobTest {

    private static final Instant NOW = Instant.parse("2026-11-29T12:00:00Z");

    @Mock
    private NotificationInboxService inboxService;

    private NotificationRetentionJob job(Duration retention) {
        return new NotificationRetentionJob(inboxService, Clock.fixed(NOW, ZoneOffset.UTC), retention);
    }

    @Test
    void deletesTheEntriesOlderThanTheRetentionCountedFromNow() {
        job(Duration.ofDays(90)).run();

        verify(inboxService).deleteOlderThan(NOW.minus(Duration.ofDays(90)));
    }

    @Test
    void aFailureIsLoggedAndDoesNotStopTheScheduler() {
        when(inboxService.deleteOlderThan(NOW.minus(Duration.ofDays(30)))).thenThrow(new IllegalStateException("db down"));

        assertDoesNotThrow(() -> job(Duration.ofDays(30)).run());
    }
}
