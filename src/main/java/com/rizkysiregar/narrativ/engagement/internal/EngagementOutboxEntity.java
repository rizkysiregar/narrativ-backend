package com.rizkysiregar.narrativ.engagement.internal;

import com.rizkysiregar.narrativ.engagement.EngagementType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;
import java.util.UUID;

/**
 * An engagement event waiting for Kafka. It is written in the transaction of the change it describes (a like, a
 * comment, a report), so the change and its event exist together or not at all; the relay publishes the rows in id
 * order and stamps {@code publishedAt}.
 */
@Entity
@Table(name = "engagement_outbox")
@Getter
@Setter
@NoArgsConstructor
public class EngagementOutboxEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "event_id", nullable = false, updatable = false)
    private UUID eventId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false, length = 30)
    private EngagementType type;

    @Column(name = "post_id", nullable = false, updatable = false)
    private UUID postId;

    @Column(name = "post_author_id", nullable = false, updatable = false)
    private UUID postAuthorId;

    @Column(name = "actor_id", nullable = false, updatable = false)
    private UUID actorId;

    @Column(name = "occurred_at", nullable = false, updatable = false)
    private Instant occurredAt;

    @Column(name = "published_at")
    private Instant publishedAt;

    public static EngagementOutboxEntity of(EngagementType type, UUID postId, UUID postAuthorId, UUID actorId,
                                            Instant occurredAt) {
        EngagementOutboxEntity row = new EngagementOutboxEntity();
        row.eventId = UUID.randomUUID();
        row.type = type;
        row.postId = postId;
        row.postAuthorId = postAuthorId;
        row.actorId = actorId;
        row.occurredAt = occurredAt;
        return row;
    }
}
