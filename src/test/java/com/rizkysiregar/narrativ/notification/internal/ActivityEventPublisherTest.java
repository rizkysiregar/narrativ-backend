package com.rizkysiregar.narrativ.notification.internal;

import com.rizkysiregar.narrativ.common.config.RabbitMQConfig;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.amqp.AmqpConnectException;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.scheduling.annotation.Async;

import java.io.IOException;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class ActivityEventPublisherTest {

    @Mock
    private RabbitTemplate rabbitTemplate;

    @InjectMocks
    private ActivityEventPublisher publisher;

    private final ActivityEvent event = ActivityEvent.builder()
            .type(NotificationType.FOLLOWED).recipientId(UUID.randomUUID()).actorId(UUID.randomUUID()).build();

    @Test
    void publishesWithTheActivityRoutingKeyAndACorrelationId() {
        publisher.publish(event);

        verify(rabbitTemplate).convertAndSend(eq(RabbitMQConfig.POST_EXCHANGE), eq(RabbitMQConfig.ACTIVITY_ROUTING_KEY),
                eq(event), any(CorrelationData.class));
    }

    @Test
    void aBrokerFailureIsThrownSoTheRegistryRetriesTheEvent() {
        doThrow(new AmqpConnectException(new IOException("broker down"))).when(rabbitTemplate)
                .convertAndSend(anyString(), anyString(), any(Object.class), any(CorrelationData.class));

        assertThrows(AmqpConnectException.class, () -> publisher.publish(event));
    }

    @Test
    void runsInTheCallersThreadBecauseTheListenerThatCallsItIsAlreadyAsynchronous() throws NoSuchMethodException {
        assertNull(ActivityEventPublisher.class.getMethod("publish", ActivityEvent.class).getAnnotation(Async.class));
    }
}
