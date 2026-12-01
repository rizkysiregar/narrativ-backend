package com.rizkysiregar.narrativ.identity.internal;

import com.rizkysiregar.narrativ.support.ModuleTest;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.rizkysiregar.narrativ.common.security.RateLimitFilter;
import com.rizkysiregar.narrativ.common.security.AppCheckFilter;
import com.rizkysiregar.narrativ.common.util.RedisUtil;
import com.rizkysiregar.narrativ.audit.AuditLogService;
import com.rizkysiregar.narrativ.email.EmailDispatcher;
import com.rizkysiregar.narrativ.storage.FileStorageService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Bean;
import org.springframework.transaction.support.TransactionTemplate;
import org.junit.jupiter.api.BeforeEach;
import com.rizkysiregar.narrativ.user.CredentialsPort;
import com.rizkysiregar.narrativ.user.events.UserDeleted;
import com.rizkysiregar.narrativ.user.events.UserUnbanned;
import java.util.Set;
import java.util.UUID;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.time.Clock;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * The identity module on its own, with the real user module: what it does when the user module announces that an
 * account was deleted or unbanned (it cuts the sessions), and the credentials port it implements for the user module.
 * Redis is a mock: the keys it is asked to delete are the contract with the token storage.
 */
@ModuleTest(extraIncludes = {"user"})
class IdentityModuleTest {

    @TestConfiguration
    static class Clocks {
        @Bean
        Clock clock() {
            return Clock.systemUTC();
        }
    }

    @MockitoBean
    ObjectMapper objectMapper;
    @MockitoBean
    RateLimitFilter rateLimitFilter;
    @MockitoBean
    AppCheckFilter appCheckFilter;
    @MockitoBean
    RedisUtil redisUtil;
    @MockitoBean
    AuditLogService auditLogService;
    @MockitoBean
    EmailDispatcher emailDispatcher;
    @MockitoBean
    FileStorageService fileStorageService;
    // @@MOCKS@@

    @Autowired
    ApplicationEventPublisher events;
    @Autowired
    TransactionTemplate transactions;
    @Autowired
    CredentialsPort credentialsPort;

    private final UUID userId = UUID.randomUUID();

    @BeforeEach
    void tokensOfTheUser() {
        reset(redisUtil);
        when(redisUtil.membersOfSet("user_refresh_tokens:" + userId)).thenReturn(Set.of("hash-1"));
    }

    private void assertSessionsCut() {
        var order = inOrder(redisUtil);
        order.verify(redisUtil).delete("refresh_token:hash-1");
        order.verify(redisUtil).delete("user_refresh_tokens:" + userId);
        // the tokens rotated in the last seconds are not in the index: their retry window closes too
        order.verify(redisUtil).set(eq("refresh_revoked:" + userId), eq("1"), anyLong());
    }

    @Test
    void anAccountDeletionCutsEverySessionOfTheUser() {
        transactions.executeWithoutResult(status -> events.publishEvent(new UserDeleted(userId)));

        assertSessionsCut();
    }

    @Test
    void anUnbanCutsTheSessionsToo() {
        transactions.executeWithoutResult(status -> events.publishEvent(new UserUnbanned(userId)));

        assertSessionsCut();
    }

    @Test
    void theCredentialsPortTheUserModuleUsesCutsTheSessionsTheSameWay() {
        credentialsPort.revokeSessions(userId);

        assertSessionsCut();
    }

    @Test
    void theUnusablePasswordHashIsNotAPasswordAnybodyCanLogInWith() {
        String hash = credentialsPort.unusablePasswordHash();

        assertThat(hash).isNotBlank();
        assertThat(hash).isNotEqualTo(credentialsPort.unusablePasswordHash());
        verifyNoInteractions(redisUtil);
    }
}
