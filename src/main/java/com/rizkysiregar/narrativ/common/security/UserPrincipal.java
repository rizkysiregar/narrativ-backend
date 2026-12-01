package com.rizkysiregar.narrativ.common.security;

import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

/**
 * The authenticated user, as the security filters and the controllers see it. It holds plain values copied from the
 * user when the request was authenticated, not the JPA entity, so this shared kernel does not depend on the user
 * module (D17 in docs/modulith-migration.md). The identity module builds it.
 *
 * <p>Deliberately not a record: a generated {@code toString} would print the password hash into logs.
 */
public class UserPrincipal implements UserDetails {

    private final UUID userId;
    private final String username;
    private final String password;
    private final String role;
    private final boolean deleted;
    private final boolean banned;
    private final String banReason;

    /**
     * @param role      the role name as stored for the user, e.g. {@code USER} or {@code ADMIN}
     * @param deleted   the user deleted their own account
     * @param banned    an admin banned the user
     * @param banReason why, shown to the banned user; may be null
     */
    public UserPrincipal(UUID userId, String username, String password, String role,
                         boolean deleted, boolean banned, String banReason) {
        this.userId = userId;
        this.username = username;
        this.password = password;
        this.role = role;
        this.deleted = deleted;
        this.banned = banned;
        this.banReason = banReason;
    }

    public UUID getUserId() {
        return userId;
    }

    /** {@code ROLE_USER} or {@code ROLE_ADMIN}. */
    @Override
    public Collection<? extends GrantedAuthority> getAuthorities() {
        return List.of(new SimpleGrantedAuthority("ROLE_" + role));
    }

    @Override
    public String getPassword() {
        return password;
    }

    @Override
    public String getUsername() {
        return username;
    }

    @Override
    public boolean isAccountNonExpired() {
        return true;
    }

    @Override
    public boolean isAccountNonLocked() {
        return true;
    }

    @Override
    public boolean isCredentialsNonExpired() {
        return true;
    }

    // "enabled" only covers the account the user deleted themselves; a ban is reported separately (USER_BANNED)
    @Override
    public boolean isEnabled() {
        return !deleted;
    }

    public String getBanReason() {
        return banReason;
    }

    public boolean isBanned() {
        return banned;
    }
}
