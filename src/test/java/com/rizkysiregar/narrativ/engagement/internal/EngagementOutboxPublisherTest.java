package com.rizkysiregar.narrativ.engagement.internal;

import com.rizkysiregar.narrativ.engagement.internal.EngagementEvent;
import com.rizkysiregar.narrativ.engagement.EngagementType;
import com.rizkysiregar.narrativ.engagement.internal.EngagementOutboxEntity;
import com.rizkysiregar.narrativ.engagement.internal.EngagementOutboxRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Pageable;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class EngagementOutboxPublisherTest {

    private static final String TOPIC = "narrativ.test.engagement.events";
    private static final Instant NOW = Instant.parse("2026-11-28T10:00:00Z");

    @Mock
    private EngagementOutboxRepository repository;
    @Mock
    private KafkaTemplate<String, EngagementEvent> kafkaTemplate;

    private EngagementOutboxPublisher publisher;

    @BeforeEach
    void setUp() {
        publisher = new EngagementOutboxPublisher(repository, kafkaTemplate,
                Clock.fixed(NOW, ZoneOffset.UTC), TOPIC, 200, Duration.ofSeconds(1));
    }

    private EngagementOutboxEntity row(EngagementType type, UUID postId) {
        return EngagementOutboxEntity.of(type, postId, UUID.randomUUID(), UUID.randomUUID(), NOW.minusSeconds(5));
    }

    private static CompletableFuture<SendResult<String, EngagementEvent>> acked() {
        return CompletableFuture.completedFuture(null);
    }

    private static CompletableFuture<SendResult<String, EngagementEvent>> failed() {
        return CompletableFuture.failedFuture(new IllegalStateException("broker not available"));
    }

    @Test
    void anotherInstanceHoldingTheRelayLockMeansNothingIsRead() {
        when(repository.tryRelayLock(EngagementOutboxPublisher.RELAY_LOCK_KEY)).thenReturn(false);

        assertEquals(0, publisher.publishBatch());

        verify(repository, never()).findUnpublished(any());
        verifyNoInteractions(kafkaTemplate);
    }

    @Test
    void anEmptyOutboxSendsNothing() {
        when(repository.tryRelayLock(EngagementOutboxPublisher.RELAY_LOCK_KEY)).thenReturn(true);
        when(repository.findUnpublished(any(Pageable.class))).thenReturn(List.of());

        assertEquals(0, publisher.publishBatch());

        verifyNoInteractions(kafkaTemplate);
    }

    @Test
    @SuppressWarnings("unchecked")
    void rowsGoOutInOrderKeyedByPostIdAndAreStampedOnlyAfterTheBrokerAcknowledged() {
        UUID postA = UUID.randomUUID();
        UUID postB = UUID.randomUUID();
        EngagementOutboxEntity first = row(EngagementType.LIKED, postA);
        EngagementOutboxEntity second = row(EngagementType.UNLIKED, postA);
        EngagementOutboxEntity third = row(EngagementType.COMMENTED, postB);
        when(repository.tryRelayLock(EngagementOutboxPublisher.RELAY_LOCK_KEY)).thenReturn(true);
        when(repository.findUnpublished(any(Pageable.class))).thenReturn(List.of(first, second, third));
        when(kafkaTemplate.send(eq(TOPIC), any(String.class), any(EngagementEvent.class)))
                .thenReturn(acked(), acked(), acked());

        assertEquals(3, publisher.publishBatch());

        ArgumentCaptor<String> keys = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<EngagementEvent> events = ArgumentCaptor.forClass(EngagementEvent.class);
        verify(kafkaTemplate, times(3)).send(eq(TOPIC), keys.capture(), events.capture());
        // the key is the post id, so the events of one post share a partition and keep their order
        assertEquals(List.of(postA.toString(), postA.toString(), postB.toString()), keys.getAllValues());
        assertEquals(List.of(EngagementType.LIKED, EngagementType.UNLIKED, EngagementType.COMMENTED),
                events.getAllValues().stream().map(EngagementEvent::type).toList());
        // the event id is the one stored with the row, so a resend is recognisable to the consumer
        assertEquals(first.getEventId(), events.getAllValues().get(0).eventId());
        assertEquals(NOW, first.getPublishedAt());
        assertEquals(NOW, second.getPublishedAt());
        assertEquals(NOW, third.getPublishedAt());
    }

    @Test
    @SuppressWarnings("unchecked")
    void theFirstFailureStopsTheStampingSoNoEventOvertakesAnother() {
        EngagementOutboxEntity first = row(EngagementType.LIKED, UUID.randomUUID());
        EngagementOutboxEntity second = row(EngagementType.UNLIKED, UUID.randomUUID());
        EngagementOutboxEntity third = row(EngagementType.COMMENTED, UUID.randomUUID());
        when(repository.tryRelayLock(EngagementOutboxPublisher.RELAY_LOCK_KEY)).thenReturn(true);
        when(repository.findUnpublished(any(Pageable.class))).thenReturn(List.of(first, second, third));
        when(kafkaTemplate.send(eq(TOPIC), any(String.class), any(EngagementEvent.class)))
                .thenReturn(acked(), failed(), acked());

        assertEquals(1, publisher.publishBatch());

        assertNotNull(first.getPublishedAt());
        // the third was accepted by the broker, but it stays unpublished: the next run sends the second first and the
        // third again (a duplicate the consumer drops by event id), which is safer than a gap in the order
        assertNull(second.getPublishedAt());
        assertNull(third.getPublishedAt());
    }

    @Test
    @SuppressWarnings("unchecked")
    void aSendThatThrowsStopsTheBatchAndLeavesTheRestUnpublished() {
        EngagementOutboxEntity first = row(EngagementType.LIKED, UUID.randomUUID());
        EngagementOutboxEntity second = row(EngagementType.UNLIKED, UUID.randomUUID());
        when(repository.tryRelayLock(EngagementOutboxPublisher.RELAY_LOCK_KEY)).thenReturn(true);
        when(repository.findUnpublished(any(Pageable.class))).thenReturn(List.of(first, second));
        when(kafkaTemplate.send(eq(TOPIC), any(String.class), any(EngagementEvent.class)))
                .thenThrow(new IllegalStateException("could not fetch metadata within max.block.ms"));

        assertEquals(0, publisher.publishBatch());

        assertNull(first.getPublishedAt());
        assertNull(second.getPublishedAt());
        verify(kafkaTemplate, times(1)).send(eq(TOPIC), any(String.class), any(EngagementEvent.class));
    }
}
