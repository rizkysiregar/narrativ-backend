/**
 * Reports, closing reports, taking content down and restoring it, and the admin lists of posts and comments.
 *
 * <p>Allowed dependencies: docs/modulith-migration.md, Phase 4.
 */
@ApplicationModule(displayName = "Moderation", allowedDependencies = {"common", "audit", "engagement", "engagement::entity", "notification", "post", "post::entity", "storage", "user", "user::entity", "user::events"})
package com.rizkysiregar.narrativ.moderation;

import org.springframework.modulith.ApplicationModule;
