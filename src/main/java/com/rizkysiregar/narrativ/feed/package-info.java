/**
 * The read side of posts: post detail, home, explore, following and search feeds, and the ranking (D12).
 *
 * <p>Allowed dependencies: docs/modulith-migration.md, Phase 4.
 */
@ApplicationModule(displayName = "Feed", allowedDependencies = {"common", "engagement", "parameter", "post", "post::entity", "social", "storage", "user", "user::entity"})
package com.rizkysiregar.narrativ.feed;

import org.springframework.modulith.ApplicationModule;
