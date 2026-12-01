package com.rizkysiregar.narrativ.email.internal;

import com.rizkysiregar.narrativ.common.config.RabbitMQConfig;
import com.rizkysiregar.narrativ.common.constant.GlobalMessage;
import com.rizkysiregar.narrativ.common.exception.BusinessException;
import com.rizkysiregar.narrativ.common.util.EmailMasking;
import com.rizkysiregar.narrativ.email.EmailDispatcher;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.core.MessagePostProcessor;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Map;
import java.util.UUID;

/**
 * Publishes the mail events. The publish is synchronous on purpose (a local broker answers in milliseconds): when
 * the broker cannot be reached the caller learns it and, for an OTP, can undo its cooldown so the user may ask again
 * at once. The SMTP send itself happens in {@link EmailConsumer}.
 */
@Component
@RequiredArgsConstructor
@Slf4j
class RabbitEmailDispatcher implements EmailDispatcher {

    private final RabbitTemplate rabbitTemplate;

    @Override
    public void sendOtp(String to, String otp, Duration validFor) {
        EmailRequestedEvent event = EmailRequestedEvent.builder()
                .eventId(UUID.randomUUID().toString())
                .kind(EmailRequestedEvent.Kind.OTP)
                .to(to)
                .otp(otp)
                .build();
        // an expired code is useless: the broker drops it instead of mailing it late
        MessagePostProcessor expire = message -> {
            message.getMessageProperties().setExpiration(String.valueOf(validFor.toMillis()));
            return message;
        };
        publish(event, expire, to);
    }

    @Override
    public void sendTemplate(String to, String subject, String template, Map<String, Object> variables) {
        EmailRequestedEvent event = EmailRequestedEvent.builder()
                .eventId(UUID.randomUUID().toString())
                .kind(EmailRequestedEvent.Kind.TEMPLATE)
                .to(to)
                .subject(subject)
                .template(template)
                .variables(variables)
                .build();
        publish(event, message -> message, to);
    }

    private void publish(EmailRequestedEvent event, MessagePostProcessor postProcessor, String to) {
        log.debug("EVENT.PUBLISH type=EmailRequested id={} kind={} to={}",
                event.getEventId(), event.getKind(), EmailMasking.maskEmail(to));
        try {
            rabbitTemplate.convertAndSend(
                    RabbitMQConfig.POST_EXCHANGE,
                    RabbitMQConfig.EMAIL_REQUESTED_ROUTING_KEY,
                    event,
                    postProcessor,
                    new CorrelationData(event.getEventId()));
        } catch (Exception e) {
            log.error("EVENT.PUBLISH.FAILED type=EmailRequested id={} kind={} reason={}",
                    event.getEventId(), event.getKind(), e.getMessage());
            throw new BusinessException(GlobalMessage.INTERNAL_ERROR, HttpStatus.INTERNAL_SERVER_ERROR);
        }
    }
}
