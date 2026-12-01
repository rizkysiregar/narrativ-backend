package com.rizkysiregar.narrativ.user;

import com.rizkysiregar.narrativ.user.entity.UserEntity;

import java.util.Optional;
import java.util.UUID;

/**
 * How the identity module finds accounts by their credentials and creates or changes them. The user module owns the
 * users table, so these writes go through it (docs/modulith-migration.md, Phase 2). Lookups ignore the case of
 * usernames and emails, which are unique regardless of case.
 */
public interface UserAccounts extends UserQueries {

    Optional<UserEntity> findByUsername(String username);

    Optional<UserEntity> findByEmail(String email);

    Optional<UserEntity> findByGoogleId(String googleId);

    /** Whether another account than {@code id} already has this email. */
    boolean existsByEmailAndIdNot(String email, UUID id);

    UserEntity save(UserEntity user);
}
