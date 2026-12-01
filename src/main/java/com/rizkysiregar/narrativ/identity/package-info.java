/**
 * Sign-in (password, Google), JWT, refresh tokens, OTP, the e-mail change, and the implementation of the user
 * module's CredentialsPort.
 *
 * <p>Allowed dependencies: docs/modulith-migration.md, Phase 4.
 */
@ApplicationModule(displayName = "Identity", allowedDependencies = {"common", "audit", "email", "user", "user::entity", "user::events"})
package com.rizkysiregar.narrativ.identity;

import org.springframework.modulith.ApplicationModule;
