package com.rizkysiregar.narrativ.identity.internal;

import com.rizkysiregar.narrativ.user.AdminCreateUserRequest;
import com.rizkysiregar.narrativ.user.CredentialsPort;
import com.rizkysiregar.narrativ.user.entity.UserEntity;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.UUID;

/** The authentication the user module asks for (D16, D32), on top of {@link AuthService}. */
@Service
@RequiredArgsConstructor
class CredentialsPortImpl implements CredentialsPort {

    private final AuthService authService;

    @Override
    public boolean confirmsIdentity(UserEntity user, String password, String idToken) {
        return authService.confirmsIdentity(user, password, idToken);
    }

    @Override
    public String unusablePasswordHash() {
        return authService.unusablePasswordHash();
    }

    @Override
    public UserEntity createSeededUser(AdminCreateUserRequest request) {
        return authService.createSeededUser(request);
    }

    @Override
    public void revokeSessions(UUID userId) {
        authService.revokeRefreshTokens(userId);
    }
}
