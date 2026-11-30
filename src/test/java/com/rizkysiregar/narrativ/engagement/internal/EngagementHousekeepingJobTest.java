package com.rizkysiregar.narrativ.engagement.internal;

import com.rizkysiregar.narrativ.engagement.internal.EngagementOutboxRepository;
import com.rizkysiregar.narrativ.engagement.internal.PostStatsRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class EngagementHousekeepingJobTest {

    private static final Instant NOW = Instant.parse("2026-11-29T12:00:00Z");

    @Mock
    private EngagementOutboxRepository outboxRepository;
    @Mock
    private PostStatsRepository statsRepository;

    private EngagementHousekeepingJob job;

    @BeforeEach
    void setUp() {
        job = new EngagementHousekeepingJob(outboxRepository, statsRepository, Clock.fixed(NOW, ZoneOffset.UTC),
                Duration.ofDays(3), Duration.ofDays(14));
    }

    @Test
    void deletesPublishedOutboxRowsAndProcessedIdsOlderThanTheirOwnRetention() {
        job.run();

        verify(outboxRepository).deletePublishedBefore(NOW.minus(Duration.ofDays(3)));
        verify(statsRepository).deleteProcessedBefore(NOW.minus(Duration.ofDays(14)));
    }

    @Test
    void aFailureIsLoggedAndDoesNotStopTheScheduler() {
        when(outboxRepository.deletePublishedBefore(any())).thenThrow(new IllegalStateException("db down"));

        assertDoesNotThrow(job::run);

        verify(statsRepository, never()).deleteProcessedBefore(any());
    }
}
