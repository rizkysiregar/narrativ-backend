package com.rizkysiregar.narrativ.engagement.internal;

import com.rizkysiregar.narrativ.engagement.internal.EngagementOutboxRepository;
import com.rizkysiregar.narrativ.engagement.internal.PostStatsRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;

/**
 * Keeps the two bookkeeping tables small: published outbox rows (Kafka has them now) and the ids of processed events.
 * An id only has to outlive the time a duplicate can still arrive, which is bounded by the topic retention (7 days),
 * so the default of 14 days is generous.
 */
@Component
@Slf4j
public class EngagementHousekeepingJob {

    private final EngagementOutboxRepository outboxRepository;
    private final PostStatsRepository statsRepository;
    private final Clock clock;
    private final Duration outboxRetention;
    private final Duration processedRetention;

    public EngagementHousekeepingJob(EngagementOutboxRepository outboxRepository,
                                     PostStatsRepository statsRepository,
                                     Clock clock,
                                     @Value("${app.engagement.outbox.retention:P3D}") Duration outboxRetention,
                                     @Value("${app.engagement.processed.retention:P14D}") Duration processedRetention) {
        this.outboxRepository = outboxRepository;
        this.statsRepository = statsRepository;
        this.clock = clock;
        this.outboxRetention = outboxRetention;
        this.processedRetention = processedRetention;
    }

    @Scheduled(initialDelayString = "${app.engagement.housekeeping.initial-delay:PT20M}",
            fixedDelayString = "${app.engagement.housekeeping.interval:PT6H}")
    @Transactional
    public void run() {
        try {
            int outbox = outboxRepository.deletePublishedBefore(clock.instant().minus(outboxRetention));
            int processed = statsRepository.deleteProcessedBefore(clock.instant().minus(processedRetention));
            log.info("ENGAGEMENT.HOUSEKEEPING outboxDeleted={} processedDeleted={}", outbox, processed);
        } catch (Exception e) {
            log.error("ENGAGEMENT.HOUSEKEEPING.FAILED reason={}", e.getMessage(), e);
        }
    }
}
