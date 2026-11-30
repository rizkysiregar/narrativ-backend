package com.rizkysiregar.narrativ.engagement.internal;

import com.rizkysiregar.narrativ.engagement.internal.EngagementOutboxRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Polls the outbox and hands it to Kafka (the "polling publisher" form of the transactional outbox). It drains the
 * table batch by batch, then sleeps until the next tick. Turn it off with {@code app.engagement.relay.enabled=false}:
 * events then keep piling up in the table, safely, until it is turned on again.
 */
@Component
@Slf4j
@RequiredArgsConstructor
@ConditionalOnProperty(name = "app.engagement.relay.enabled", havingValue = "true", matchIfMissing = true)
public class EngagementOutboxRelay {

    private final EngagementOutboxPublisher publisher;
    private final EngagementOutboxRepository repository;

    @Scheduled(initialDelayString = "${app.engagement.relay.initial-delay:PT10S}",
            fixedDelayString = "${app.engagement.relay.interval:PT1S}")
    public void run() {
        try {
            int published;
            do {
                published = publisher.publishBatch();
            } while (published >= publisher.batchSize());
        } catch (Exception e) {
            // the rows are still in the table: the next tick tries again
            log.error("ENGAGEMENT.RELAY.FAILED unpublished={} reason={}", unpublishedOrUnknown(), e.toString());
        }
    }

    private long unpublishedOrUnknown() {
        try {
            return repository.countByPublishedAtIsNull();
        } catch (Exception e) {
            return -1;
        }
    }
}
