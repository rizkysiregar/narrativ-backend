/**
 * Likes and comments, the engagement outbox and the Kafka projector behind the post statistics (ADR 0001).
 *
 * <p>Allowed dependencies: docs/modulith-migration.md, Phase 4.
 */
@ApplicationModule(displayName = "Engagement", allowedDependencies = {"common", "post", "post::entity", "social", "user", "user::entity", "user::events"})
package com.rizkysiregar.narrativ.engagement;

import org.springframework.modulith.ApplicationModule;
