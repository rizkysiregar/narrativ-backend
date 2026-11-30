/**
 * Admin audit log: who did what to which target. A leaf module: it depends on no other module, so every module may
 * write audit entries (D18).
 *
 * <p>Allowed dependencies: docs/modulith-migration.md, Phase 4.
 */
@ApplicationModule(displayName = "Audit", allowedDependencies = {"common"})
package com.rizkysiregar.narrativ.audit;

import org.springframework.modulith.ApplicationModule;
