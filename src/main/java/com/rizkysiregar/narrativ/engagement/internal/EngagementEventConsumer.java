package com.rizkysiregar.narrativ.engagement.internal;

import com.rizkysiregar.narrativ.engagement.internal.EngagementEvent;
import com.rizkysiregar.narrativ.engagement.internal.PostStatsProjector;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/**
 * Reads the engagement log and keeps post_stats up to date. Its consumer group is its own
 * ({@code <group>-post-stats}), so a future consumer of the same topic (trending, analytics) reads every event
 * independently, with its own position in the log.
 * <p>
 * Failures are handled by the container's error handler (see KafkaConfig): a failing event is retried with a pause,
 * and when it still fails, or can never succeed, it moves to the dead-letter topic so the events behind it go on.
 * The offset is committed by the container only after this method returned.
 */
@Component
@Slf4j
@RequiredArgsConstructor
@ConditionalOnProperty(name = "app.engagement.projector.enabled", havingValue = "true", matchIfMissing = true)
public class EngagementEventConsumer {

    private final PostStatsProjector projector;

    @KafkaListener(id = "post-stats-projector",
            topics = "${app.kafka.topics.engagement-events}",
            groupId = "${spring.kafka.consumer.group-id}-post-stats")
    public void onEvent(ConsumerRecord<String, EngagementEvent> record) {
        log.debug("ENGAGEMENT.CONSUME partition={} offset={} key={}", record.partition(), record.offset(), record.key());
        projector.apply(record.value());
    }
}
