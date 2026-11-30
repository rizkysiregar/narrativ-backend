package com.rizkysiregar.narrativ.notification.internal;

import com.rizkysiregar.narrativ.notification.internal.BroadcastRequestedEvent;
import com.rizkysiregar.narrativ.notification.internal.NotificationBroadcastEntity;
import com.rizkysiregar.narrativ.notification.internal.BroadcastAudience;
import com.rizkysiregar.narrativ.notification.internal.BroadcastStatus;
import com.rizkysiregar.narrativ.notification.internal.NotificationBroadcastRepository;
import com.rizkysiregar.narrativ.notification.internal.BroadcastDispatcher;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class BroadcastConsumerTest {

    @Mock
    private NotificationBroadcastRepository broadcastRepository;
    @Mock
    private BroadcastDispatcher dispatcher;
    @Mock
    private TransactionTemplate transactionTemplate;

    private BroadcastConsumer consumer;
    private final UUID id = UUID.randomUUID();
    private NotificationBroadcastEntity broadcast;

    @BeforeEach
    @SuppressWarnings({"unchecked", "rawtypes"})
    void setUp() {
        consumer = new BroadcastConsumer(broadcastRepository, dispatcher, transactionTemplate);
        lenient().when(transactionTemplate.execute(any())).thenAnswer(i -> ((TransactionCallback) i.getArgument(0)).doInTransaction(null));
        lenient().doAnswer(i -> {
            ((Consumer) i.getArgument(0)).accept(null);
            return null;
        }).when(transactionTemplate).executeWithoutResult(any());
        broadcast = NotificationBroadcastEntity.builder().id(id).adminId(UUID.randomUUID()).topic("audience:ALL")
                .audience(BroadcastAudience.ALL).title("Promo").body("Diskon").status(BroadcastStatus.SENDING).build();
    }

    @Test
    void aQueuedBroadcastIsPushedAndRecordedWithItsCounts() {
        when(broadcastRepository.claim(id)).thenReturn(1);
        when(broadcastRepository.findById(id)).thenReturn(Optional.of(broadcast));
        when(dispatcher.dispatch(BroadcastAudience.ALL, "Promo", "Diskon")).thenReturn(new BroadcastDispatcher.Outcome(8, 1, 2));

        consumer.handle(new BroadcastRequestedEvent(id));

        assertEquals(BroadcastStatus.PARTIAL, broadcast.getStatus());
        assertEquals(8, broadcast.getSentCount());
        assertEquals(1, broadcast.getInvalidatedCount());
        assertEquals(2, broadcast.getFailedCount());
        assertNull(broadcast.getError());
        verify(broadcastRepository).save(broadcast);
    }

    @Test
    void aRedeliveredMessageForABroadcastAlreadyClaimedSendsNothing() {
        when(broadcastRepository.claim(id)).thenReturn(0);

        consumer.handle(new BroadcastRequestedEvent(id));

        verifyNoInteractions(dispatcher);
        verify(broadcastRepository, never()).save(any());
    }

    @Test
    void anEventWithoutAnIdIsSkipped() {
        consumer.handle(new BroadcastRequestedEvent(null));

        verifyNoInteractions(broadcastRepository, dispatcher);
    }

    @Test
    void anUnexpectedFailureMarksTheBroadcastFailedWithTheReasonAndDoesNotRetry() {
        when(broadcastRepository.claim(id)).thenReturn(1);
        when(broadcastRepository.findById(id)).thenReturn(Optional.of(broadcast));
        when(dispatcher.dispatch(any(), any(), any())).thenThrow(new IllegalStateException("db gone"));

        consumer.handle(new BroadcastRequestedEvent(id));

        assertEquals(BroadcastStatus.FAILED, broadcast.getStatus());
        assertEquals("db gone", broadcast.getError());
        verify(broadcastRepository).save(broadcast);
    }
}
