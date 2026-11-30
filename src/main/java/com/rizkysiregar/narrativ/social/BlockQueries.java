package com.rizkysiregar.narrativ.social;

import java.util.List;
import java.util.UUID;

/** Whether users blocked each other, for the modules that hide blocked users (docs/modulith-migration.md, Phase 2). */
public interface BlockQueries {

    /** Whether either of the two blocked the other. */
    boolean existsBetween(UUID a, UUID b);

    /** Everyone the user blocked or was blocked by, for filters that cannot use a subquery. */
    List<UUID> findRelatedUserIds(UUID userId);
}
