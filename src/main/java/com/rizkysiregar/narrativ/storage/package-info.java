/**
 * Object storage (MinIO): presigned upload and download URLs, deleting objects, file access rules. A leaf module.
 *
 * <p>Allowed dependencies: docs/modulith-migration.md, Phase 4.
 */
@ApplicationModule(displayName = "Object storage", allowedDependencies = {"common"})
package com.rizkysiregar.narrativ.storage;

import org.springframework.modulith.ApplicationModule;
