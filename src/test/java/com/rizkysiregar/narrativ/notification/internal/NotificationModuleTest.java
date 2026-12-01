package com.rizkysiregar.narrativ.notification.internal;

import com.rizkysiregar.narrativ.support.ModuleTest;
import com.rizkysiregar.narrativ.social.FollowQueries;
import com.rizkysiregar.narrativ.post.PostQueries;
import com.rizkysiregar.narrativ.common.messaging.EventDeduplicator;
import com.rizkysiregar.narrativ.parameter.FeatureFlagService;
import com.rizkysiregar.narrativ.social.BlockQueries;
import com.rizkysiregar.narrativ.engagement.EngagementQueries;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;
import org.junit.jupiter.api.AfterEach;
import com.rizkysiregar.narrativ.user.events.UserDeleted;
import java.util.UUID;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.time.Clock;

import static org.assertj.core.api.Assertions.assertThat;

@ModuleTest(extraIncludes = {"user"})
class NotificationModuleTest {

    @TestConfiguration
    static class Clocks {
        @Bean
        Clock clock() {
            return Clock.systemUTC();
        }
    }

    @MockitoBean
    com.rizkysiregar.narrativ.notification.FirebaseNotificationService firebaseNotificationService;
    @MockitoBean
    com.rizkysiregar.narrativ.storage.FileStorageService fileStorageService;
    @MockitoBean
    com.rizkysiregar.narrativ.audit.AuditLogService auditLogService;
    @MockitoBean
    com.rizkysiregar.narrativ.email.EmailDispatcher emailDispatcher;
    @MockitoBean
    com.rizkysiregar.narrativ.user.CredentialsPort credentialsPort;
    @MockitoBean
    FollowQueries followQueries;
    @MockitoBean
    PostQueries postQueries;
    @MockitoBean
    EventDeduplicator eventDeduplicator;
    @MockitoBean
    FeatureFlagService featureFlagService;
    @MockitoBean
    FirebaseTokenService firebaseTokenService; // needs a service account key
    @MockitoBean
    BlockQueries blockQueries;
    @MockitoBean
    EngagementQueries engagementQueries;
    // @@MOCKS@@

    @Autowired
    ApplicationEventPublisher events;
    @Autowired
    TransactionTemplate transactions;
    @Autowired
    JdbcTemplate jdbc;

    @AfterEach
    void clean() {
        jdbc.update("DELETE FROM user_device");
    }

    private void device(UUID userId, String token) {
        jdbc.update("INSERT INTO user_device (id, user_id, platform, push_token, is_active) VALUES (?, ?, 'ANDROID', ?, true)",
                UUID.randomUUID(), userId, token);
    }

    private int devicesOf(UUID userId) {
        return jdbc.queryForObject("SELECT count(*) FROM user_device WHERE user_id = ?", Integer.class, userId);
    }

    @Test
    void deletingAnAccountRemovesItsDevicesInTheSameTransactionAndOnlyThose() {
        UUID leaving = UUID.randomUUID();
        UUID staying = UUID.randomUUID();
        device(leaving, "token-1");
        device(leaving, "token-2");
        device(staying, "token-3");

        transactions.executeWithoutResult(status -> events.publishEvent(new UserDeleted(leaving)));

        assertThat(devicesOf(leaving)).isZero();
        assertThat(devicesOf(staying)).isEqualTo(1);
    }

    @Test
    void ifTheTransactionOfTheDeletionRollsBackTheDevicesStay() {
        UUID leaving = UUID.randomUUID();
        device(leaving, "token-1");

        transactions.executeWithoutResult(status -> {
            events.publishEvent(new UserDeleted(leaving));
            status.setRollbackOnly();
        });

        assertThat(devicesOf(leaving)).isEqualTo(1);
    }
}
