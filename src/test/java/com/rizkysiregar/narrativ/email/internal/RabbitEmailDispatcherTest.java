package com.rizkysiregar.narrativ.email.internal;

import com.rizkysiregar.narrativ.common.config.RabbitMQConfig;
import com.rizkysiregar.narrativ.common.exception.BusinessException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessagePostProcessor;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.http.HttpStatus;

import java.time.Duration;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class RabbitEmailDispatcherTest {

    @Mock
    private RabbitTemplate rabbitTemplate;

    @InjectMocks
    private RabbitEmailDispatcher dispatcher;

    @Test
    void anOtpIsPublishedWithTheLifeOfTheCodeAsExpiry() {
        dispatcher.sendOtp("a@mail.com", "123456", Duration.ofMinutes(5));

        ArgumentCaptor<EmailRequestedEvent> event = ArgumentCaptor.forClass(EmailRequestedEvent.class);
        ArgumentCaptor<MessagePostProcessor> post = ArgumentCaptor.forClass(MessagePostProcessor.class);
        ArgumentCaptor<CorrelationData> correlation = ArgumentCaptor.forClass(CorrelationData.class);
        verify(rabbitTemplate).convertAndSend(eq(RabbitMQConfig.POST_EXCHANGE),
                eq(RabbitMQConfig.EMAIL_REQUESTED_ROUTING_KEY), event.capture(), post.capture(), correlation.capture());
        assertEquals(EmailRequestedEvent.Kind.OTP, event.getValue().getKind());
        assertEquals("a@mail.com", event.getValue().getTo());
        assertEquals("123456", event.getValue().getOtp());
        assertEquals(event.getValue().getEventId(), correlation.getValue().getId());
        Message message = post.getValue().postProcessMessage(new Message(new byte[0], new MessageProperties()));
        assertEquals("300000", message.getMessageProperties().getExpiration());
    }

    @Test
    void aTemplateMailIsPublishedWithoutExpiry() {
        dispatcher.sendTemplate("a@mail.com", "Hi", "comment-reply", Map.of("username", "a"));

        ArgumentCaptor<EmailRequestedEvent> event = ArgumentCaptor.forClass(EmailRequestedEvent.class);
        ArgumentCaptor<MessagePostProcessor> post = ArgumentCaptor.forClass(MessagePostProcessor.class);
        verify(rabbitTemplate).convertAndSend(eq(RabbitMQConfig.POST_EXCHANGE),
                eq(RabbitMQConfig.EMAIL_REQUESTED_ROUTING_KEY), event.capture(), post.capture(), any(CorrelationData.class));
        assertEquals(EmailRequestedEvent.Kind.TEMPLATE, event.getValue().getKind());
        assertEquals("Hi", event.getValue().getSubject());
        assertEquals("comment-reply", event.getValue().getTemplate());
        assertNotNull(event.getValue().getEventId());
        Message message = post.getValue().postProcessMessage(new Message(new byte[0], new MessageProperties()));
        assertNull(message.getMessageProperties().getExpiration());
    }

    @Test
    void aBrokerThatCannotBeReachedIsReportedToTheCaller() {
        doThrow(new RuntimeException("broker down")).when(rabbitTemplate).convertAndSend(
                any(String.class), any(String.class), any(Object.class), any(MessagePostProcessor.class),
                any(CorrelationData.class));

        BusinessException e = assertThrows(BusinessException.class,
                () -> dispatcher.sendOtp("a@mail.com", "123456", Duration.ofMinutes(1)));

        assertEquals(HttpStatus.INTERNAL_SERVER_ERROR, e.getHttpStatus());
    }
}
