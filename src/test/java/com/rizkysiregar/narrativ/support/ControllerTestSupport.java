package com.rizkysiregar.narrativ.support;

import com.rizkysiregar.narrativ.identity.internal.UserPrincipals;
import com.rizkysiregar.narrativ.common.web.CustomResponseAdvise;
import com.rizkysiregar.narrativ.common.web.RestErrorHandlerControllerAdviser;
import com.rizkysiregar.narrativ.common.security.UserPrincipal;
import com.rizkysiregar.narrativ.user.entity.UserEntity;
import com.rizkysiregar.narrativ.user.Role;
import org.springframework.data.web.PageableHandlerMethodArgumentResolver;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.method.annotation.AuthenticationPrincipalArgumentResolver;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.UUID;

/**
 * Builds a MockMvc for one or more controllers without starting Spring: the services behind them are mocks.
 * It proves the HTTP side of a controller (route, validation, status, JSON envelope, which user id reaches the service);
 * who may call an endpoint is decided by method security and is covered by the security tests.
 */
public final class ControllerTestSupport {

    private ControllerTestSupport() {
    }

    /** The controllers behind the same error handling and response envelope as in the running application. */
    public static MockMvc standalone(Object... controllers) {
        return MockMvcBuilders.standaloneSetup(controllers)
                .setControllerAdvice(new RestErrorHandlerControllerAdviser(), new CustomResponseAdvise())
                .setCustomArgumentResolvers(new AuthenticationPrincipalArgumentResolver(), new PageableHandlerMethodArgumentResolver())
                .build();
    }

    /** Makes the next requests come from this user; pair it with {@link #clearAuthentication()} in {@code @AfterEach}. */
    public static UserPrincipal authenticateAs(UUID userId, Role role) {
        UserEntity user = new UserEntity();
        user.setId(userId);
        user.setUsername("user-" + userId.toString().substring(0, 8));
        user.setRole(role);
        UserPrincipal principal = UserPrincipals.from(user);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities()));
        return principal;
    }

    public static UUID authenticateAsUser() {
        UUID id = UUID.randomUUID();
        authenticateAs(id, Role.USER);
        return id;
    }

    public static void clearAuthentication() {
        SecurityContextHolder.clearContext();
    }
}
