package com.rizkysiregar.narrativ.email.internal;

import com.rizkysiregar.narrativ.common.config.RabbitMQConfig;
import com.rizkysiregar.narrativ.common.messaging.EventDeduplicator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class EmailConsumerTest {

    @Mock
    private IEmailService emailService;
    @Mock
    private EventDeduplicator deduplicator;

    @InjectMocks
    private EmailConsumer consumer;

    private static EmailRequestedEvent otp() {
        return EmailRequestedEvent.builder().eventId("e1").kind(EmailRequestedEvent.Kind.OTP)
                .to("a@mail.com").otp("123456").build();
    }

    private static EmailRequestedEvent template() {
        return EmailRequestedEvent.builder().eventId("e2").kind(EmailRequestedEvent.Kind.TEMPLATE)
                .to("a@mail.com").subject("Hi").template("comment-reply").variables(Map.of("username", "a")).build();
    }

    @Test
    void anOtpEventSendsTheOtpEmail() {
        when(deduplicator.tryReserve(RabbitMQConfig.EMAIL_CONSUMER, "e1")).thenReturn(true);
        when(emailService.sendOtpEmail("a@mail.com", "123456")).thenReturn(true);

        consumer.handleEmailRequested(otp());

        verify(emailService).sendOtpEmail("a@mail.com", "123456");
    }

    @Test
    void aTemplateEventSendsTheTemplateWithItsVariables() {
        when(deduplicator.tryReserve(RabbitMQConfig.EMAIL_CONSUMER, "e2")).thenReturn(true);

        consumer.handleEmailRequested(template());

        verify(emailService).sendEmailTemplate("a@mail.com", "Hi", "comment-reply", Map.of("username", "a"));
    }

    @Test
    void aRedeliveredEventIsNotSentTwice() {
        when(deduplicator.tryReserve(RabbitMQConfig.EMAIL_CONSUMER, "e1")).thenReturn(false);

        consumer.handleEmailRequested(otp());

        verifyNoInteractions(emailService);
    }

    @Test
    void anOtpThatCannotBeSentFailsTheMessageAndFreesTheReservation() {
        when(deduplicator.tryReserve(RabbitMQConfig.EMAIL_CONSUMER, "e1")).thenReturn(true);
        when(emailService.sendOtpEmail(anyString(), anyString())).thenReturn(false);

        assertThrows(IllegalStateException.class, () -> consumer.handleEmailRequested(otp()));

        verify(deduplicator).release(RabbitMQConfig.EMAIL_CONSUMER, "e1");
    }

    @Test
    void aFailedTemplateSendRethrowsAndFreesTheReservation() {
        RuntimeException failure = new RuntimeException("smtp down");
        when(deduplicator.tryReserve(RabbitMQConfig.EMAIL_CONSUMER, "e2")).thenReturn(true);
        doThrow(failure).when(emailService).sendEmailTemplate(any(), anyString(), anyString(), any());

        RuntimeException thrown = assertThrows(RuntimeException.class, () -> consumer.handleEmailRequested(template()));

        assertSame(failure, thrown);
        verify(deduplicator).release(RabbitMQConfig.EMAIL_CONSUMER, "e2");
    }

    @Test
    void anEventWithoutAnIdIsSentWithoutDeduplication() {
        EmailRequestedEvent event = EmailRequestedEvent.builder().kind(EmailRequestedEvent.Kind.TEMPLATE)
                .to("a@mail.com").subject("Hi").template("t").build();

        consumer.handleEmailRequested(event);

        verify(deduplicator, never()).tryReserve(anyString(), anyString());
        verify(emailService).sendEmailTemplate("a@mail.com", "Hi", "t", null);
    }

    @Test
    void theEventHidesAddressCodeAndVariablesInToString() {
        String text = otp().toString();
        org.junit.jupiter.api.Assertions.assertFalse(text.contains("a@mail.com") || text.contains("123456"));
        org.junit.jupiter.api.Assertions.assertFalse(template().toString().contains("username"));
    }
}
