/**
 * The Marpokat chat integration: chat token, direct messages, and freezing a chat when a block changes.
 *
 * <p>Allowed dependencies: docs/modulith-migration.md, Phase 4.
 */
@ApplicationModule(displayName = "Chat", allowedDependencies = {"common", "parameter", "social", "social::events", "user", "user::entity"})
package com.rizkysiregar.narrativ.chat;

import org.springframework.modulith.ApplicationModule;
