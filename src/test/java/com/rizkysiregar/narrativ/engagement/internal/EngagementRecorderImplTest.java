package com.rizkysiregar.narrativ.engagement.internal;

import com.rizkysiregar.narrativ.engagement.EngagementType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class EngagementRecorderImplTest {

    @Mock
    private EngagementOutbox engagementOutbox;

    @InjectMocks
    private EngagementRecorderImpl recorder;

    @Test
    void recordsTheFactInTheOutbox() {
        UUID post = UUID.randomUUID();
        UUID author = UUID.randomUUID();
        UUID actor = UUID.randomUUID();

        recorder.record(EngagementType.REPORTED, post, author, actor);

        verify(engagementOutbox).record(EngagementType.REPORTED, post, author, actor);
    }

    @Test
    void refusesToRunWithoutATransaction() throws NoSuchMethodException {
        Transactional transactional = EngagementRecorderImpl.class
                .getMethod("record", EngagementType.class, UUID.class, UUID.class, UUID.class)
                .getAnnotation(Transactional.class);

        assertEquals(Propagation.MANDATORY, transactional.propagation());
    }
}
