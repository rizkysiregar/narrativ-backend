package com.rizkysiregar.narrativ.engagement.internal;

import com.rizkysiregar.narrativ.engagement.EngagementRecorder;
import com.rizkysiregar.narrativ.engagement.EngagementType;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/** The engagement module's recording API on top of the outbox. */
@Service
@RequiredArgsConstructor
class EngagementRecorderImpl implements EngagementRecorder {

    private final EngagementOutbox engagementOutbox;

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void record(EngagementType type, UUID postId, UUID postAuthorId, UUID actorId) {
        engagementOutbox.record(type, postId, postAuthorId, actorId);
    }
}
