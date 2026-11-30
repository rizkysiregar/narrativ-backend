package com.rizkysiregar.narrativ.engagement.internal;

import com.rizkysiregar.narrativ.common.config.RabbitMQConfig;
import com.rizkysiregar.narrativ.engagement.events.PostLikedEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;

import java.util.UUID;

/** Publishes the first like of a post to RabbitMQ for the push and the inbox entry of the post's author. */
@Component
@RequiredArgsConstructor
@Slf4j
public class PostLikedEventPublisher {
    private final RabbitTemplate rabbitTemplate;

    /**
     * Fire-and-forget, on its own executor: the like is already saved, so a slow or unreachable broker must neither
     * block the request nor turn it into an error. Publish failures are logged.
     */
    @Async("postEventExecutor")
    public void publishPostLiked(PostLikedEvent event) {
        String eventId = UUID.randomUUID().toString();
        log.debug("EVENT.PUBLISH type=PostLiked id={} postId={}", eventId, event.getPostId());
        try {
            rabbitTemplate.convertAndSend(
                    RabbitMQConfig.POST_EXCHANGE,
                    RabbitMQConfig.POST_LIKED_ROUTING_KEY,
                    event,
                    new CorrelationData(eventId)
            );
        } catch (Exception e) {
            log.error("EVENT.PUBLISH.FAILED type=PostLiked id={} postId={} reason={}",
                    eventId, event.getPostId(), e.getMessage());
        }
    }
}
