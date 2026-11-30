/**
 * The admin dashboard numbers. A read side over several tables (D3, D31).
 *
 * <p>Allowed dependencies: docs/modulith-migration.md, Phase 4.
 */
@ApplicationModule(displayName = "Metrics", allowedDependencies = {"common", "moderation"})
package com.rizkysiregar.narrativ.metrics;

import org.springframework.modulith.ApplicationModule;
