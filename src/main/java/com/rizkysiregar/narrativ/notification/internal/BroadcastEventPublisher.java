package com.rizkysiregar.narrativ.notification.internal;

import com.rizkysiregar.narrativ.common.config.RabbitMQConfig;
import com.rizkysiregar.narrativ.notification.internal.BroadcastRequestedEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.stereotype.Component;

import java.util.UUID;

@Component
@RequiredArgsConstructor
@Slf4j
public class BroadcastEventPublisher {

    private final RabbitTemplate rabbitTemplate;

    /**
     * Called after the QUEUED row committed. Unlike a like or a new post, a lost message here would leave the
     * broadcast QUEUED for good, so a publish failure is rethrown (the admin sees it, the row stays QUEUED and is
     * visible in the history) instead of only being logged.
     */
    public void publish(UUID broadcastId) {
        log.debug("EVENT.PUBLISH type=BroadcastRequested broadcastId={}", broadcastId);
        rabbitTemplate.convertAndSend(RabbitMQConfig.POST_EXCHANGE, RabbitMQConfig.BROADCAST_ROUTING_KEY,
                new BroadcastRequestedEvent(broadcastId), new CorrelationData(broadcastId.toString()));
    }
}
