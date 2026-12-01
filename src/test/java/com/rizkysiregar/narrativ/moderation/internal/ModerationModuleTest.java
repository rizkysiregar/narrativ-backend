package com.rizkysiregar.narrativ.moderation.internal;

import com.rizkysiregar.narrativ.audit.AuditLogService;
import com.rizkysiregar.narrativ.common.exception.BusinessException;
import com.rizkysiregar.narrativ.common.util.Operation;
import com.rizkysiregar.narrativ.moderation.ReportStatus;
import com.rizkysiregar.narrativ.notification.FirebaseNotificationService;
import com.rizkysiregar.narrativ.post.ModerationStatus;
import com.rizkysiregar.narrativ.post.PostCommands;
import com.rizkysiregar.narrativ.post.PostQueries;
import com.rizkysiregar.narrativ.post.entity.PostEntity;
import com.rizkysiregar.narrativ.storage.FileStorageService;
import com.rizkysiregar.narrativ.support.ModuleTest;
import com.rizkysiregar.narrativ.user.CredentialsPort;
import com.rizkysiregar.narrativ.user.entity.UserEntity;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The moderation module on its own, on a real PostgreSQL, with the real post, engagement, user and social modules
 * behind it: a report on a post, its resolution by a takedown that closes the other reports of the same post in the
 * same transaction, and what stays untouched when the action is refused.
 */
@ModuleTest(extraIncludes = {"post", "engagement", "user", "social"})
class ModerationModuleTest {

    @TestConfiguration
    static class Clocks {
        @Bean
        Clock clock() {
            return Clock.systemUTC();
        }
    }

    // what the moderation module uses from modules that are not started, and what the started ones need in turn
    @MockitoBean
    FileStorageService fileStorageService;
    @MockitoBean
    AuditLogService auditLogService;
    @MockitoBean
    FirebaseNotificationService firebaseNotificationService;
    @MockitoBean
    CredentialsPort credentialsPort;

    @Autowired
    ReportService reports;
    @Autowired
    PostCommands postCommands;
    @Autowired
    PostQueries postQueries;
    @Autowired
    EntityManager entityManager;
    @Autowired
    TransactionTemplate transactions;
    @Autowired
    JdbcTemplate jdbc;

    private final UUID admin = UUID.randomUUID();

    @AfterEach
    void clean() {
        jdbc.update("DELETE FROM engagement_outbox");
        jdbc.update("DELETE FROM reports");
        jdbc.update("DELETE FROM post_stats");
        jdbc.update("DELETE FROM posts");
        jdbc.update("DELETE FROM users");
    }

    private UserEntity user(String username) {
        UserEntity user = new UserEntity();
        user.setUsername(username);
        user.setEmail(username + "@mail.com");
        user.setPassword("hash");
        user.setFirstName("First");
        user.setLastName("Last");
        user.setCreatedAt(LocalDateTime.now());
        entityManager.persist(user);
        entityManager.flush();
        return user;
    }

    /** One post of an author and the ids of three other users: [postId, authorId, reporter1, reporter2]. */
    private UUID[] postWithReporters() {
        return transactions.execute(status -> {
            UserEntity author = user("ani");
            PostEntity post = PostEntity.builder().user(author).caption("reported").createdAt(LocalDateTime.now()).build();
            entityManager.persist(post);
            entityManager.flush();
            return new UUID[]{post.getId(), author.getId(), user("budi").getId(), user("citra").getId()};
        });
    }

    private Operation report(UUID reporter, UUID postId, ReportReason reason) {
        return reports.createReport(reporter, new CreateReportRequest(ReportTargetType.POST, postId.toString(), reason, null));
    }

    private UUID reportId(UUID reporter) {
        return jdbc.queryForObject("SELECT id FROM reports WHERE reporter_id = ?", UUID.class, reporter);
    }

    private int outbox(String type) {
        return jdbc.queryForObject("SELECT count(*) FROM engagement_outbox WHERE type = ?", Integer.class, type);
    }

    private String statusOf(UUID reporter) {
        return jdbc.queryForObject("SELECT status FROM reports WHERE reporter_id = ?", String.class, reporter);
    }

    @Test
    void aReportOnAPostIsStoredOpenAndCountedForTheRanking() {
        UUID[] ids = postWithReporters();

        assertThat(report(ids[2], ids[0], ReportReason.SPAM)).isEqualTo(Operation.CREATED);

        assertThat(statusOf(ids[2])).isEqualTo("OPEN");
        assertThat(outbox("REPORTED")).isEqualTo(1);
    }

    @Test
    void aSecondReportOfTheSameUserOnTheSamePostAndAReportOnOwnPostAreRefused() {
        UUID[] ids = postWithReporters();
        report(ids[2], ids[0], ReportReason.SPAM);

        assertThatThrownBy(() -> report(ids[2], ids[0], ReportReason.SPAM)).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> report(ids[1], ids[0], ReportReason.SPAM)).isInstanceOf(BusinessException.class);

        assertThat(jdbc.queryForObject("SELECT count(*) FROM reports", Integer.class)).isEqualTo(1);
        assertThat(outbox("REPORTED")).isEqualTo(1);
    }

    @Test
    void resolvingWithATakedownTakesThePostDownAndClosesTheOtherOpenReportsOfIt() {
        UUID[] ids = postWithReporters();
        report(ids[2], ids[0], ReportReason.SPAM);
        report(ids[3], ids[0], ReportReason.HARASSMENT);

        reports.resolve(reportId(ids[2]).toString(), new ResolveReportRequest(ReportAction.TAKEDOWN, "clear spam"), admin);

        assertThat(postQueries.findById(ids[0]).orElseThrow().getModerationStatus()).isEqualTo(ModerationStatus.TAKEN_DOWN);
        assertThat(statusOf(ids[2])).isEqualTo("RESOLVED");
        assertThat(statusOf(ids[3])).isEqualTo("RESOLVED");
        assertThat(jdbc.queryForObject("SELECT resolution_note FROM reports WHERE reporter_id = ?", String.class, ids[2]))
                .isEqualTo("clear spam");
        // every report closed on a post is one open report less for the ranking
        assertThat(outbox("REPORT_CLOSED")).isEqualTo(2);
    }

    @Test
    void aRefusedActionRollsTheWholeResolutionBackAndTheReportStaysOpen() {
        UUID[] ids = postWithReporters();
        report(ids[2], ids[0], ReportReason.SPAM);
        transactions.executeWithoutResult(status -> postCommands.takeDown(ids[0], admin, "already"));

        assertThatThrownBy(() -> reports.resolve(reportId(ids[2]).toString(),
                new ResolveReportRequest(ReportAction.TAKEDOWN, "second takedown"), admin))
                .isInstanceOf(BusinessException.class);

        assertThat(statusOf(ids[2])).isEqualTo("OPEN");
        assertThat(outbox("REPORT_CLOSED")).isZero();
    }

    @Test
    void dismissingClosesOnlyThatReportWithoutTouchingThePost() {
        UUID[] ids = postWithReporters();
        report(ids[2], ids[0], ReportReason.SPAM);
        report(ids[3], ids[0], ReportReason.SPAM);

        reports.dismiss(reportId(ids[2]).toString(), new DismissReportRequest("not a violation"), admin);

        assertThat(statusOf(ids[2])).isEqualTo(ReportStatus.DISMISSED.name());
        assertThat(statusOf(ids[3])).isEqualTo("OPEN");
        assertThat(postQueries.findById(ids[0]).orElseThrow().getModerationStatus()).isEqualTo(ModerationStatus.ACTIVE);
        assertThat(outbox("REPORT_CLOSED")).isEqualTo(1);
    }
}
