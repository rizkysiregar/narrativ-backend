package com.rizkysiregar.narrativ.engagement.internal;

import com.rizkysiregar.narrativ.engagement.EngagementType;
import com.rizkysiregar.narrativ.engagement.internal.EngagementOutboxEntity;
import com.rizkysiregar.narrativ.engagement.internal.EngagementOutboxRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.UUID;

/**
 * The only way the services say "this happened to a post". The event is written to the outbox table in the
 * transaction of the change itself (the like, the comment, the report), so the two commit or roll back together.
 * Publishing to Kafka is the relay's job and happens after the commit, which is why a broker that is down never
 * fails a request and never loses an event.
 */
@Component
@RequiredArgsConstructor
public class EngagementOutbox {

    private final EngagementOutboxRepository repository;
    private final Clock clock;

    /** Must run inside the transaction of the change; refuses to run without one. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void record(EngagementType type, UUID postId, UUID postAuthorId, UUID actorId) {
        repository.save(EngagementOutboxEntity.of(type, postId, postAuthorId, actorId, clock.instant()));
    }
}
