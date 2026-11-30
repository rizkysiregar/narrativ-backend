package com.rizkysiregar.narrativ.identity.internal;

import com.rizkysiregar.narrativ.user.events.UserDeleted;
import com.rizkysiregar.narrativ.user.events.UserUnbanned;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class UserSessionListenerTest {

    @Mock
    private AuthService authService;

    @InjectMocks
    private UserSessionListener listener;

    @Test
    void aDeletedAccountLosesItsSessions() {
        UUID id = UUID.randomUUID();

        listener.onDeleted(new UserDeleted(id));

        verify(authService).revokeRefreshTokens(id);
    }

    @Test
    void aDeletionCutsTheSessionsBeforeAnyOtherListenerRemovesAnything() throws NoSuchMethodException {
        Order order = UserSessionListener.class.getDeclaredMethod("onDeleted", UserDeleted.class).getAnnotation(Order.class);

        assertEquals(Ordered.HIGHEST_PRECEDENCE, order.value());
    }

    @Test
    void anUnbannedUserLosesTheSessionsFromBeforeTheBan() {
        UUID id = UUID.randomUUID();

        listener.onUnbanned(new UserUnbanned(id));

        verify(authService).revokeRefreshTokens(id);
    }
}
