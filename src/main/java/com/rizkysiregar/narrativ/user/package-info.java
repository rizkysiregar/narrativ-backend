/**
 * The user account and profile, the profile image, admin user management, and the lifecycle events of an account
 * (D4). Defines the CredentialsPort that identity implements (D16).
 *
 * <p>Allowed dependencies: docs/modulith-migration.md, Phase 4.
 */
@ApplicationModule(displayName = "User", allowedDependencies = {"common", "audit", "storage"})
package com.rizkysiregar.narrativ.user;

import org.springframework.modulith.ApplicationModule;
