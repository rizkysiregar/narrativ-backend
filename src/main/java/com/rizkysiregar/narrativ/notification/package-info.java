/**
 * The in-app inbox, push notifications, devices, broadcasts and templates, and the listeners that turn events of
 * other modules into notifications (D19, D33).
 *
 * <p>Allowed dependencies: docs/modulith-migration.md, Phase 4.
 */
@ApplicationModule(displayName = "Notification", allowedDependencies = {"common", "audit", "email", "engagement", "engagement::events", "parameter", "post", "post::entity", "post::events", "social", "social::events", "storage", "user", "user::entity", "user::events"})
package com.rizkysiregar.narrativ.notification;

import org.springframework.modulith.ApplicationModule;
