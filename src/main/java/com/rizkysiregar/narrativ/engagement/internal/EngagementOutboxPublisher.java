package com.rizkysiregar.narrativ.engagement.internal;

import com.rizkysiregar.narrativ.engagement.internal.EngagementEvent;
import com.rizkysiregar.narrativ.engagement.internal.EngagementOutboxEntity;
import com.rizkysiregar.narrativ.engagement.internal.EngagementOutboxRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/**
 * Sends one batch of the outbox to Kafka. The rows are taken in id order under a database lock, sent with the post
 * id as the message key (one post, one partition, in order), and stamped as published only after the broker
 * acknowledged them. The first failure stops the batch: the rows behind it stay unpublished and go out in the next
 * run, so the order of a post's events is never swapped.
 * <p>
 * This is at-least-once: if the application dies after Kafka accepted a row but before the stamp is committed, the
 * row is sent again. The consumer drops the repeat by event id.
 */
@Service
@Slf4j
public class EngagementOutboxPublisher {

    /** Arbitrary constant: names the advisory lock that makes one instance the relay at a time. */
    static final long RELAY_LOCK_KEY = 7_204_001L;

    private final EngagementOutboxRepository repository;
    private final KafkaTemplate<String, EngagementEvent> kafkaTemplate;
    private final Clock clock;
    private final String topic;
    private final int batchSize;
    private final Duration sendTimeout;

    public EngagementOutboxPublisher(EngagementOutboxRepository repository,
                                     KafkaTemplate<String, EngagementEvent> kafkaTemplate,
                                     Clock clock,
                                     @Value("${app.kafka.topics.engagement-events}") String topic,
                                     @Value("${app.engagement.relay.batch-size:200}") int batchSize,
                                     @Value("${app.engagement.relay.send-timeout:PT10S}") Duration sendTimeout) {
        this.repository = repository;
        this.kafkaTemplate = kafkaTemplate;
        this.clock = clock;
        this.topic = topic;
        this.batchSize = batchSize;
        this.sendTimeout = sendTimeout;
    }

    public int batchSize() {
        return batchSize;
    }

    /** Publishes up to one batch and returns how many rows Kafka acknowledged (0 when idle or not the relay). */
    @Transactional
    public int publishBatch() {
        if (!repository.tryRelayLock(RELAY_LOCK_KEY)) {
            return 0;
        }
        List<EngagementOutboxEntity> rows = repository.findUnpublished(PageRequest.of(0, batchSize));
        if (rows.isEmpty()) {
            return 0;
        }

        // all sends first, so the producer can batch them; then wait for the acknowledgements in order
        List<CompletableFuture<SendResult<String, EngagementEvent>>> sends = new ArrayList<>(rows.size());
        for (EngagementOutboxEntity row : rows) {
            try {
                sends.add(kafkaTemplate.send(topic, row.getPostId().toString(), toEvent(row)));
            } catch (RuntimeException e) {
                // e.g. the broker cannot be reached: nothing behind this row may overtake it
                log.warn("ENGAGEMENT.RELAY.SEND.FAILED outboxId={} reason={}", row.getId(), e.toString());
                break;
            }
        }

        Instant publishedAt = clock.instant();
        int published = 0;
        for (int i = 0; i < sends.size(); i++) {
            try {
                sends.get(i).get(sendTimeout.toMillis(), TimeUnit.MILLISECONDS);
                rows.get(i).setPublishedAt(publishedAt);
                published++;
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            } catch (Exception e) {
                log.warn("ENGAGEMENT.RELAY.ACK.FAILED outboxId={} published={} reason={}",
                        rows.get(i).getId(), published, e.toString());
                break;
            }
        }
        log.debug("ENGAGEMENT.RELAY.BATCH rows={} published={}", rows.size(), published);
        return published;
    }

    private static EngagementEvent toEvent(EngagementOutboxEntity row) {
        return new EngagementEvent(row.getEventId(), row.getType(), row.getPostId(), row.getPostAuthorId(),
                row.getActorId(), row.getOccurredAt());
    }
}
