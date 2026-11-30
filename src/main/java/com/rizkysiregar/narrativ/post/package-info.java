/**
 * The write side of posts: create, delete, media, upload URLs, the video thumbnail flow, and the changes moderation
 * and engagement trigger (D12, D28).
 *
 * <p>Allowed dependencies: docs/modulith-migration.md, Phase 4.
 */
@ApplicationModule(displayName = "Post", allowedDependencies = {"common", "storage", "user", "user::entity", "user::events"})
package com.rizkysiregar.narrativ.post;

import org.springframework.modulith.ApplicationModule;
