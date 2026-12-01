package com.rizkysiregar.narrativ.identity.internal;

import com.rizkysiregar.narrativ.common.security.UserPrincipal;
import com.rizkysiregar.narrativ.user.Role;
import com.rizkysiregar.narrativ.user.UserStatus;
import com.rizkysiregar.narrativ.user.entity.UserEntity;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.GrantedAuthority;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class UserPrincipalsTest {

    private static UserEntity user() {
        UserEntity user = new UserEntity();
        user.setId(UUID.randomUUID());
        user.setUsername("budi");
        user.setPassword("{bcrypt}hash");
        user.setRole(Role.USER);
        return user;
    }

    @Test
    void copiesWhatTheSecurityLayerNeeds() {
        UserEntity user = user();

        UserPrincipal principal = UserPrincipals.from(user);

        assertThat(principal.getUserId()).isEqualTo(user.getId());
        assertThat(principal.getUsername()).isEqualTo("budi");
        assertThat(principal.getPassword()).isEqualTo("{bcrypt}hash");
        assertThat(principal.getAuthorities()).extracting(GrantedAuthority::getAuthority).containsExactly("ROLE_USER");
        assertThat(principal.isEnabled()).isTrue();
        assertThat(principal.isBanned()).isFalse();
        assertThat(principal.isAccountNonExpired()).isTrue();
        assertThat(principal.isAccountNonLocked()).isTrue();
        assertThat(principal.isCredentialsNonExpired()).isTrue();
    }

    @Test
    void anAdminGetsTheAdminRole() {
        UserEntity admin = user();
        admin.setRole(Role.ADMIN);

        assertThat(UserPrincipals.from(admin).getAuthorities())
                .extracting(GrantedAuthority::getAuthority).containsExactly("ROLE_ADMIN");
    }

    @Test
    void aDeletedAccountIsNotEnabledAndABanIsReportedWithItsReason() {
        UserEntity deleted = user();
        deleted.setDeleted(true);
        UserEntity banned = user();
        banned.setStatus(UserStatus.BANNED);
        banned.setBanReason("spam");

        assertThat(UserPrincipals.from(deleted).isEnabled()).isFalse();
        UserPrincipal bannedPrincipal = UserPrincipals.from(banned);
        assertThat(bannedPrincipal.isEnabled()).isTrue();
        assertThat(bannedPrincipal.isBanned()).isTrue();
        assertThat(bannedPrincipal.getBanReason()).isEqualTo("spam");
    }

    @Test
    void neverPrintsThePasswordHash() {
        assertThat(UserPrincipals.from(user()).toString()).doesNotContain("hash");
    }
}
