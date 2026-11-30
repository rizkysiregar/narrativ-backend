package com.rizkysiregar.narrativ.engagement;

import java.util.UUID;

/**
 * How other modules say "this happened to a post" (a report, a closed report). The fact is written to the engagement
 * outbox in the caller's transaction, so the change and its event commit or roll back together (ADR 0001, D20 in
 * docs/modulith-migration.md). Refuses to run without a transaction.
 */
public interface EngagementRecorder {

    void record(EngagementType type, UUID postId, UUID postAuthorId, UUID actorId);
}
