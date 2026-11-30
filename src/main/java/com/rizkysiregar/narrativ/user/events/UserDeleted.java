package com.rizkysiregar.narrativ.user.events;

import java.util.UUID;

/**
 * The user deleted their own account. Published by the user module after it anonymized the user row, inside the same
 * transaction: every module removes what it holds about the user in a synchronous listener, so the whole deletion
 * commits or rolls back together (docs/modulith-migration.md, D4 and §4.1).
 */
public record UserDeleted(UUID userId) {
}
