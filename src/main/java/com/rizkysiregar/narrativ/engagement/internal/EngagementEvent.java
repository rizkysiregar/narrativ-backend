package com.rizkysiregar.narrativ.engagement.internal;

import com.rizkysiregar.narrativ.engagement.EngagementType;
import java.time.Instant;
import java.util.UUID;

/**
 * A fact that went through Kafka: "this happened to this post". It is immutable and carries its own id, because the
 * log is at-least-once: the same event can arrive twice and the consumer must be able to tell.
 * <p>
 * The Kafka message key is the {@code postId}, so every event of one post lands on one partition and is read in the
 * order it was written. The post author travels along as a fact, so a consumer can decide what counts (the ranking
 * ignores the author's own likes and comments) without a lookup.
 */
public record EngagementEvent(
        UUID eventId,
        EngagementType type,
        UUID postId,
        UUID postAuthorId,
        UUID actorId,
        Instant occurredAt) {
}
