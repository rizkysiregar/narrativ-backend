package com.rizkysiregar.narrativ.identity.internal;

import com.rizkysiregar.narrativ.user.AdminCreateUserRequest;
import com.rizkysiregar.narrativ.user.entity.UserEntity;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CredentialsPortImplTest {

    @Mock
    private AuthService authService;

    @InjectMocks
    private CredentialsPortImpl port;

    @Test
    void delegatesEveryCallToTheAuthService() {
        UserEntity user = new UserEntity();
        UUID id = UUID.randomUUID();
        var request = new AdminCreateUserRequest("sari", "password123", "sari@mail.com", "Sari", "Wulandari");
        when(authService.confirmsIdentity(user, "pw", null)).thenReturn(true);
        when(authService.unusablePasswordHash()).thenReturn("hash");
        when(authService.createSeededUser(request)).thenReturn(user);

        assertTrue(port.confirmsIdentity(user, "pw", null));
        assertEquals("hash", port.unusablePasswordHash());
        assertSame(user, port.createSeededUser(request));
        port.revokeSessions(id);

        verify(authService).revokeRefreshTokens(id);
    }
}
