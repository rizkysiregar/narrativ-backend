package com.rizkysiregar.narrativ.engagement.internal;

import com.rizkysiregar.narrativ.common.config.RabbitMQConfig;
import com.rizkysiregar.narrativ.engagement.events.PostLikedEvent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;

import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class PostLikedEventPublisherTest {

    @Mock
    private RabbitTemplate rabbitTemplate;

    @InjectMocks
    private PostLikedEventPublisher publisher;

    @Test
    void publishesPostLikedWithItsOwnRoutingKey() {
        PostLikedEvent event = PostLikedEvent.builder().postId(UUID.randomUUID()).build();

        publisher.publishPostLiked(event);

        verify(rabbitTemplate).convertAndSend(
                eq(RabbitMQConfig.POST_EXCHANGE),
                eq(RabbitMQConfig.POST_LIKED_ROUTING_KEY),
                eq(event),
                any(CorrelationData.class));
    }

    @Test
    void doesNotPropagatePublishFailure() {
        PostLikedEvent event = PostLikedEvent.builder().postId(UUID.randomUUID()).build();
        doThrow(new RuntimeException("broker down")).when(rabbitTemplate)
                .convertAndSend(anyString(), anyString(), any(Object.class), any(CorrelationData.class));

        publisher.publishPostLiked(event);
    }
}
