/**
 * The post and post media entities, published to the modules whose JPA entities and queries reference them
 * (D2 in docs/modulith-migration.md). Other modules read them; only the post module writes them.
 */
@NamedInterface("entity")
package com.rizkysiregar.narrativ.post.entity;

import org.springframework.modulith.NamedInterface;
