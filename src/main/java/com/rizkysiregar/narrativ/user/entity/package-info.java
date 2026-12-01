/**
 * The user entity, published to the modules whose JPA entities and queries reference it (D2 in
 * docs/modulith-migration.md). Other modules read it; only the user module writes it.
 */
@NamedInterface("entity")
package com.rizkysiregar.narrativ.user.entity;

import org.springframework.modulith.NamedInterface;
