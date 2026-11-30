package com.rizkysiregar.narrativ.identity.internal;

import com.rizkysiregar.narrativ.user.events.UserDeleted;
import com.rizkysiregar.narrativ.user.events.UserUnbanned;
import lombok.RequiredArgsConstructor;
import org.springframework.context.event.EventListener;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * Ends the sessions of a user when their account is deleted or their ban is lifted. Synchronous, in the transaction of
 * the change: a failure rolls the change back. On unban that matters, because a session from before the ban must never
 * silently come back (D4, §4.1 of docs/modulith-migration.md).
 */
@Component
@RequiredArgsConstructor
class UserSessionListener {

    private final AuthService authService;

    // first among the listeners of a deletion: cut the sessions before anything else is removed
    @EventListener
    @Order(Ordered.HIGHEST_PRECEDENCE)
    void onDeleted(UserDeleted event) {
        authService.revokeRefreshTokens(event.userId());
    }

    @EventListener
    void onUnbanned(UserUnbanned event) {
        authService.revokeRefreshTokens(event.userId());
    }
}
