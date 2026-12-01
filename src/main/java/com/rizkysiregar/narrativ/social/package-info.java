/**
 * Follows, blocks, and the views of other users: the public profile and the user search.
 *
 * <p>Allowed dependencies: docs/modulith-migration.md, Phase 4.
 */
@ApplicationModule(displayName = "Social", allowedDependencies = {"common", "user", "user::entity", "user::events"})
package com.rizkysiregar.narrativ.social;

import org.springframework.modulith.ApplicationModule;
