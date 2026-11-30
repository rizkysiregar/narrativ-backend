/**
 * Shared kernel: response envelope and error handling, constants, i18n, infrastructure configuration, request
 * security filters (App Check, rate limit), the authenticated principal, and helpers without business meaning.
 *
 * <p>An open module: every module may use all of its packages. It must not depend on any other module
 * (docs/modulith-migration.md, §3.2 and D17).
 */
@ApplicationModule(displayName = "Common", type = ApplicationModule.Type.OPEN)
package com.rizkysiregar.narrativ.common;

import org.springframework.modulith.ApplicationModule;
