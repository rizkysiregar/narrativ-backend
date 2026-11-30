package com.rizkysiregar.narrativ.identity.internal;

import com.rizkysiregar.narrativ.common.security.UserPrincipal;
import com.rizkysiregar.narrativ.user.UserStatus;
import com.rizkysiregar.narrativ.user.entity.UserEntity;

/** Builds the authenticated principal from a user: the values the security layer needs, copied once (D17). */
public final class UserPrincipals {

    private UserPrincipals() {
    }

    public static UserPrincipal from(UserEntity user) {
        return new UserPrincipal(
                user.getId(),
                user.getUsername(),
                user.getPassword(),
                user.getRole().name(),
                user.isDeleted(),
                user.getStatus() == UserStatus.BANNED,
                user.getBanReason());
    }
}
