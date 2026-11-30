/**
 * The comment entity and the post statistics read model, published to the modules whose JPA entities and
 * queries reference them (D2, D3 in docs/modulith-migration.md). Other modules read them; only the engagement module
 * writes them.
 */
@NamedInterface("entity")
package com.rizkysiregar.narrativ.engagement.entity;

import org.springframework.modulith.NamedInterface;
