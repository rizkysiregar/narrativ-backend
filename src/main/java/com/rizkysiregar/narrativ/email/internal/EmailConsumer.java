package com.rizkysiregar.narrativ.email.internal;

import com.rizkysiregar.narrativ.common.config.RabbitMQConfig;
import com.rizkysiregar.narrativ.common.messaging.EventDeduplicator;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

/**
 * Sends the mails asked for through {@link com.rizkysiregar.narrativ.email.EmailDispatcher}. A failed send throws,
 * so the listener retries and then dead-letters the message; the reservation is released first so a retry is not
 * taken for a duplicate.
 */
@Component
@Slf4j
@RequiredArgsConstructor
class EmailConsumer {

    private final IEmailService emailService;
    private final EventDeduplicator deduplicator;

    @RabbitListener(queues = RabbitMQConfig.EMAIL_SEND_QUEUE)
    public void handleEmailRequested(EmailRequestedEvent event) {
        String eventKey = event.getEventId();
        if (eventKey != null && !deduplicator.tryReserve(RabbitMQConfig.EMAIL_CONSUMER, eventKey)) {
            log.debug("EMAIL.SKIPPED reason=already_processed eventId={}", eventKey);
            return;
        }
        log.debug("EMAIL.EVENT.RECEIVED eventId={} kind={}", eventKey, event.getKind());
        try {
            send(event);
        } catch (RuntimeException e) {
            log.error("EMAIL.FAILED eventId={} kind={} reason={}", eventKey, event.getKind(), e.getMessage());
            if (eventKey != null) {
                deduplicator.release(RabbitMQConfig.EMAIL_CONSUMER, eventKey);
            }
            throw e;
        }
    }

    private void send(EmailRequestedEvent event) {
        if (event.getKind() == EmailRequestedEvent.Kind.OTP) {
            if (!emailService.sendOtpEmail(event.getTo(), event.getOtp())) {
                throw new IllegalStateException("otp email could not be sent");
            }
            return;
        }
        emailService.sendEmailTemplate(event.getTo(), event.getSubject(), event.getTemplate(), event.getVariables());
    }
}
