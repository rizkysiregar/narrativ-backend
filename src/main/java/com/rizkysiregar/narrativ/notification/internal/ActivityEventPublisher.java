package com.rizkysiregar.narrativ.notification.internal;

import com.rizkysiregar.narrativ.common.config.RabbitMQConfig;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.stereotype.Component;

import java.util.UUID;

@Component
@RequiredArgsConstructor
@Slf4j
public class ActivityEventPublisher {
    private final RabbitTemplate rabbitTemplate;

    /**
     * Sends the event to RabbitMQ. Synchronous, and a failure is thrown: the caller is a module listener whose event
     * stays in the event publication registry until this returns, so a broker outage is retried instead of lost.
     */
    public void publish(ActivityEvent event) {
        String eventId = UUID.randomUUID().toString();
        log.debug("EVENT.PUBLISH type=Activity/{} id={} recipientId={}", event.getType(), eventId, event.getRecipientId());
        rabbitTemplate.convertAndSend(
                RabbitMQConfig.POST_EXCHANGE,
                RabbitMQConfig.ACTIVITY_ROUTING_KEY,
                event,
                new CorrelationData(eventId)
        );
    }
}
