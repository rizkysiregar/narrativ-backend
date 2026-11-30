package com.rizkysiregar.narrativ.user;

import com.rizkysiregar.narrativ.user.entity.UserEntity;

import java.util.UUID;

/**
 * What the user module needs from authentication, defined here and implemented by the identity module, so user does not
 * depend on identity (docs/modulith-migration.md, D16 and D32).
 */
public interface CredentialsPort {

    /** Whether the password, or the fresh Google id token, proves that the caller owns the account. */
    boolean confirmsIdentity(UserEntity user, String password, String idToken);

    /** A password hash nobody can sign in with, for an account that was deleted. */
    String unusablePasswordHash();

    /** Creates and saves an account that an admin seeds (username and e-mail checks, password hash, audit entry). */
    UserEntity createSeededUser(AdminCreateUserRequest request);

    /** Ends every session of the user (their refresh tokens). */
    void revokeSessions(UUID userId);
}
