package com.rizkysiregar.narrativ.engagement.internal;

import com.rizkysiregar.narrativ.engagement.internal.EngagementOutboxRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class EngagementOutboxRelayTest {

    @Mock
    private EngagementOutboxPublisher publisher;
    @Mock
    private EngagementOutboxRepository repository;

    @InjectMocks
    private EngagementOutboxRelay relay;

    @Test
    void anEmptyOutboxIsOneCheck() {
        when(publisher.batchSize()).thenReturn(100);
        when(publisher.publishBatch()).thenReturn(0);

        relay.run();

        verify(publisher, times(1)).publishBatch();
    }

    @Test
    void aPartialBatchMeansTheTableIsDrainedSoItStops() {
        when(publisher.batchSize()).thenReturn(100);
        when(publisher.publishBatch()).thenReturn(99);

        relay.run();

        verify(publisher, times(1)).publishBatch();
    }

    @Test
    void fullBatchesKeepGoingUntilOneIsNotFull() {
        when(publisher.batchSize()).thenReturn(100);
        when(publisher.publishBatch()).thenReturn(100, 100, 40);

        relay.run();

        verify(publisher, times(3)).publishBatch();
    }

    @Test
    void aFailureIsLoggedWithTheBacklogAndDoesNotStopTheScheduler() {
        when(publisher.publishBatch()).thenThrow(new IllegalStateException("kafka down"));
        when(repository.countByPublishedAtIsNull()).thenReturn(12L);

        assertDoesNotThrow(relay::run);

        // the rows stay in the table, so the next tick simply tries again
        verify(repository).countByPublishedAtIsNull();
    }

    @Test
    void aFailureIsStillHandledWhenEvenTheBacklogCannotBeCounted() {
        when(publisher.publishBatch()).thenThrow(new IllegalStateException("kafka down"));
        when(repository.countByPublishedAtIsNull()).thenThrow(new IllegalStateException("db down"));

        assertDoesNotThrow(relay::run);
    }
}
