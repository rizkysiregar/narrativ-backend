package com.rizkysiregar.narrativ.engagement.internal;

import com.rizkysiregar.narrativ.engagement.internal.PostStatsRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PostStatsReconcileJobTest {

    private static final Instant NOW = Instant.parse("2026-11-29T12:00:00Z");

    @Mock
    private PostStatsRepository statsRepository;

    private PostStatsReconcileJob job(Duration window) {
        return new PostStatsReconcileJob(statsRepository, Clock.fixed(NOW, ZoneOffset.UTC), window);
    }

    @Test
    void reconcilesThePostsOfTheWindowUsingTheServerLocalTimeOfThePostsColumn() {
        job(Duration.ofDays(7)).run();

        // posts.created_at has no zone and is written with the server clock, so the cut-off is a local date time
        LocalDateTime since = LocalDateTime.ofInstant(NOW, ZoneId.systemDefault()).minusDays(7);
        verify(statsRepository).reconcileSince(since);
    }

    @Test
    void aFailureIsLoggedAndDoesNotStopTheScheduler() {
        when(statsRepository.reconcileSince(any())).thenThrow(new IllegalStateException("db down"));

        assertDoesNotThrow(() -> job(Duration.ofDays(7)).run());
    }
}
