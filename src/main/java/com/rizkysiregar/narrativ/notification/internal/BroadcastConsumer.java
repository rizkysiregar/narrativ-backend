package com.rizkysiregar.narrativ.notification.internal;

import com.rizkysiregar.narrativ.common.config.RabbitMQConfig;
import com.rizkysiregar.narrativ.notification.internal.BroadcastRequestedEvent;
import com.rizkysiregar.narrativ.notification.internal.NotificationBroadcastEntity;
import com.rizkysiregar.narrativ.notification.internal.BroadcastStatus;
import com.rizkysiregar.narrativ.notification.internal.NotificationBroadcastRepository;
import com.rizkysiregar.narrativ.notification.internal.BroadcastDispatcher;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Pushes a queued admin broadcast to its devices and records the outcome. The broadcast is claimed first (QUEUED to
 * SENDING in one statement), so a redelivered message never sends the same push twice: for a push to everybody,
 * a missed device is better than a duplicate. A broadcast found stuck in SENDING after a crash is visible in the
 * admin history.
 */
@Component
@Slf4j
@RequiredArgsConstructor
public class BroadcastConsumer {

    private static final int ERROR_MAX = 500;

    private final NotificationBroadcastRepository broadcastRepository;
    private final BroadcastDispatcher dispatcher;
    private final TransactionTemplate transactionTemplate;

    @RabbitListener(queues = RabbitMQConfig.BROADCAST_QUEUE)
    public void handle(BroadcastRequestedEvent event) {
        if (event.getBroadcastId() == null) {
            log.warn("BROADCAST.SKIPPED reason=missing_id");
            return;
        }
        Integer claimed = transactionTemplate.execute(tx -> broadcastRepository.claim(event.getBroadcastId()));
        if (claimed == null || claimed == 0) {
            log.info("BROADCAST.SKIPPED reason=not_queued broadcastId={}", event.getBroadcastId());
            return;
        }
        NotificationBroadcastEntity broadcast = broadcastRepository.findById(event.getBroadcastId()).orElseThrow();
        try {
            BroadcastDispatcher.Outcome outcome = dispatcher.dispatch(broadcast.getAudience(), broadcast.getTitle(), broadcast.getBody());
            finish(broadcast, outcome.status(), outcome, null);
        } catch (RuntimeException e) {
            log.error("BROADCAST.FAILED broadcastId={} reason={}", broadcast.getId(), e.getMessage(), e);
            String message = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            finish(broadcast, BroadcastStatus.FAILED, new BroadcastDispatcher.Outcome(broadcast.getSentCount(), 0, 0),
                    message.length() > ERROR_MAX ? message.substring(0, ERROR_MAX) : message);
        }
    }

    private void finish(NotificationBroadcastEntity broadcast, BroadcastStatus status, BroadcastDispatcher.Outcome outcome,
                        String error) {
        transactionTemplate.executeWithoutResult(tx -> {
            broadcast.setStatus(status);
            broadcast.setSentCount(outcome.sent());
            broadcast.setInvalidatedCount(outcome.invalidated());
            broadcast.setFailedCount(outcome.failed());
            broadcast.setError(error);
            broadcastRepository.save(broadcast);
        });
    }
}
