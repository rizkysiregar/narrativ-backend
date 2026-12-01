package com.rizkysiregar.narrativ.user;

import com.rizkysiregar.narrativ.audit.AuditLogService;
import com.rizkysiregar.narrativ.common.exception.BusinessException;
import com.rizkysiregar.narrativ.post.entity.PostEntity;
import com.rizkysiregar.narrativ.storage.FileStorageService;
import com.rizkysiregar.narrativ.support.ModuleTest;
import com.rizkysiregar.narrativ.user.entity.UserEntity;
import com.rizkysiregar.narrativ.user.internal.DeleteAccountRequest;
import com.rizkysiregar.narrativ.user.internal.UpdateMyUserRequest;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.core.task.SyncTaskExecutor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.util.concurrent.Executor;
import java.time.LocalDateTime;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * The user module on its own, with the real post, engagement and social modules listening to what it announces:
 * deleting an account. This is the flow that crosses the most module boundaries, so it is checked end to end on a
 * real PostgreSQL: what is removed or anonymized in every module, that it all happens in the caller's transaction, and
 * that the files are deleted only after the commit.
 */
@ModuleTest(extraIncludes = {"post", "engagement", "social"})
class UserModuleTest {

    @TestConfiguration
    static class Clocks {
        @Bean
        Clock clock() {
            return Clock.systemUTC();
        }

        /** The executor of the application's async configuration is not started; running in the caller keeps the test deterministic. */
        @Bean
        Executor mediaCleanupExecutor() {
            return new SyncTaskExecutor();
        }
    }

    // what the user module uses from modules that are not started (identity implements the credentials port and revokes
    // the sessions when it hears UserDeleted; identity and notification are not part of this test)
    @MockitoBean
    FileStorageService fileStorageService;
    @MockitoBean
    AuditLogService auditLogService;
    @MockitoBean
    CredentialsPort credentialsPort;

    @Autowired
    UserManagementService users;
    @Autowired
    EntityManager entityManager;
    @Autowired
    TransactionTemplate transactions;
    @Autowired
    JdbcTemplate jdbc;

    @BeforeEach
    void identityIsConfirmed() {
        reset(fileStorageService);
        when(credentialsPort.confirmsIdentity(any(), any(), any())).thenReturn(true);
        when(credentialsPort.unusablePasswordHash()).thenReturn("unusable");
    }

    @AfterEach
    void clean() {
        jdbc.update("DELETE FROM user_blocks");
        jdbc.update("DELETE FROM follows");
        jdbc.update("DELETE FROM engagement_outbox");
        jdbc.update("DELETE FROM post_stats");
        jdbc.update("DELETE FROM likes");
        jdbc.update("DELETE FROM comments");
        jdbc.update("DELETE FROM post_media");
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

    private UUID post(UserEntity author) {
        PostEntity post = PostEntity.builder().user(author).caption("a post").createdAt(LocalDateTime.now()).build();
        entityManager.persist(post);
        entityManager.flush();
        return post.getId();
    }

    /**
     * Ani, who is deleting her account, and Budi, another user. Ani has a post with a photo, a comment and a like on
     * Budi's post, follows Budi and blocks Citra's account; Budi has a like on Ani's post. Returns [ani, budi, aniPost,
     * budiPost, aniComment].
     */
    private UUID[] scenario() {
        return transactions.execute(status -> {
            UserEntity ani = user("ani");
            UserEntity budi = user("budi");
            UserEntity citra = user("citra");
            UUID aniPost = post(ani);
            UUID budiPost = post(budi);
            jdbc.update("INSERT INTO post_media (id, post_id, position, media_key, media_type, created_at) "
                    + "VALUES (?, ?, 0, 'ani/POST_FEED/a.jpg', 'IMAGE', now())", UUID.randomUUID(), aniPost);
            UUID comment = UUID.randomUUID();
            jdbc.update("INSERT INTO comments (id, post_id, user_id, content, created_at, moderation_status) "
                    + "VALUES (?, ?, ?, 'my comment', now(), 'ACTIVE')", comment, budiPost, ani.getId());
            jdbc.update("INSERT INTO likes (id, user_id, post_id, created_at) VALUES (?, ?, ?, now())",
                    UUID.randomUUID(), ani.getId(), budiPost);
            jdbc.update("INSERT INTO likes (id, user_id, post_id, created_at) VALUES (?, ?, ?, now())",
                    UUID.randomUUID(), budi.getId(), aniPost);
            jdbc.update("INSERT INTO follows (id, follower_id, followed_id, created_at) VALUES (?, ?, ?, now())",
                    UUID.randomUUID(), ani.getId(), budi.getId());
            jdbc.update("INSERT INTO user_blocks (id, blocker_id, blocked_id, created_at) VALUES (?, ?, ?, now())",
                    UUID.randomUUID(), ani.getId(), citra.getId());
            return new UUID[]{ani.getId(), budi.getId(), aniPost, budiPost, comment};
        });
    }

    private int count(String sql, Object... args) {
        return jdbc.queryForObject(sql, Integer.class, args);
    }

    @Test
    void deletingAnAccountAnonymizesItAndEveryModuleRemovesWhatItHoldsInTheSameTransaction() {
        UUID[] ids = scenario();

        users.deleteMyAccount(ids[0], new DeleteAccountRequest("secret", null));

        // user: anonymized and flagged, credentials unusable
        assertThat(jdbc.queryForObject("SELECT is_deleted FROM users WHERE id = ?", Boolean.class, ids[0])).isTrue();
        assertThat(jdbc.queryForObject("SELECT username FROM users WHERE id = ?", String.class, ids[0])).startsWith("del_");
        assertThat(jdbc.queryForObject("SELECT password FROM users WHERE id = ?", String.class, ids[0])).isEqualTo("unusable");
        // post: her posts are soft deleted and their media rows are gone
        assertThat(jdbc.queryForObject("SELECT is_deleted FROM posts WHERE id = ?", Boolean.class, ids[2])).isTrue();
        assertThat(count("SELECT count(*) FROM post_media WHERE post_id = ?", ids[2])).isZero();
        assertThat(jdbc.queryForObject("SELECT is_deleted FROM posts WHERE id = ?", Boolean.class, ids[3])).isFalse();
        // engagement: her comment on Budi's post stays but its text is gone, her likes are gone, Budi's like stays
        assertThat(jdbc.queryForObject("SELECT content FROM comments WHERE id = ?", String.class, ids[4])).isEqualTo("[deleted]");
        assertThat(count("SELECT count(*) FROM likes WHERE user_id = ?", ids[0])).isZero();
        assertThat(count("SELECT count(*) FROM likes WHERE user_id = ?", ids[1])).isEqualTo(1);
        // ... and the like she gave to Budi's post is announced as an unlike, for the counters
        assertThat(count("SELECT count(*) FROM engagement_outbox WHERE type = 'UNLIKED' AND post_id = ?", ids[3])).isEqualTo(1);
        // social: her follows and blocks are gone
        assertThat(count("SELECT count(*) FROM follows WHERE follower_id = ?", ids[0])).isZero();
        assertThat(count("SELECT count(*) FROM user_blocks WHERE blocker_id = ?", ids[0])).isZero();
        // the files go after the commit
        verify(fileStorageService).deleteObject("ani/POST_FEED/a.jpg");
    }

    @Test
    void theBioIsStoredTrimmedClearedAndErasedWithTheAccount() {
        UUID id = scenario()[0];
        java.util.function.Supplier<String> bio = () -> jdbc.queryForObject("SELECT bio FROM users WHERE id = ?", String.class, id);

        users.updateMyProfile(id, new UpdateMyUserRequest(null, null, null, null, null, "  Penulis kopi  "));
        assertThat(bio.get()).isEqualTo("Penulis kopi");

        users.updateMyProfile(id, new UpdateMyUserRequest(null, null, null, null, null, "x".repeat(160)));
        assertThat(bio.get()).hasSize(160);

        users.updateMyProfile(id, new UpdateMyUserRequest(null, null, "Anita", null, null, null));
        assertThat(bio.get()).hasSize(160); // not sent: unchanged

        users.updateMyProfile(id, new UpdateMyUserRequest(null, null, null, null, null, " "));
        assertThat(bio.get()).isNull();

        users.updateMyProfile(id, new UpdateMyUserRequest(null, null, null, null, null, "private words"));
        users.deleteMyAccount(id, new DeleteAccountRequest("secret", null));
        assertThat(bio.get()).isNull();
    }

    @Test
    void ifTheCallersTransactionRollsBackNothingOfItSurvivesAndNoFileIsDeleted() {
        UUID[] ids = scenario();

        transactions.executeWithoutResult(status -> {
            users.deleteMyAccount(ids[0], new DeleteAccountRequest("secret", null));
            status.setRollbackOnly();
        });

        assertThat(jdbc.queryForObject("SELECT is_deleted FROM users WHERE id = ?", Boolean.class, ids[0])).isFalse();
        assertThat(jdbc.queryForObject("SELECT username FROM users WHERE id = ?", String.class, ids[0])).isEqualTo("ani");
        assertThat(jdbc.queryForObject("SELECT is_deleted FROM posts WHERE id = ?", Boolean.class, ids[2])).isFalse();
        assertThat(count("SELECT count(*) FROM post_media WHERE post_id = ?", ids[2])).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT content FROM comments WHERE id = ?", String.class, ids[4])).isEqualTo("my comment");
        assertThat(count("SELECT count(*) FROM likes WHERE user_id = ?", ids[0])).isEqualTo(1);
        assertThat(count("SELECT count(*) FROM follows WHERE follower_id = ?", ids[0])).isEqualTo(1);
        verifyNoInteractions(fileStorageService);
    }

    @Test
    void anAccountThatCannotConfirmItsIdentityIsLeftAlone() {
        UUID[] ids = scenario();
        when(credentialsPort.confirmsIdentity(any(), any(), any())).thenReturn(false);

        assertThatThrownBy(() -> users.deleteMyAccount(ids[0], new DeleteAccountRequest("wrong", null)))
                .isInstanceOf(BusinessException.class);

        assertThat(jdbc.queryForObject("SELECT is_deleted FROM users WHERE id = ?", Boolean.class, ids[0])).isFalse();
        assertThat(jdbc.queryForObject("SELECT is_deleted FROM posts WHERE id = ?", Boolean.class, ids[2])).isFalse();
        assertThat(count("SELECT count(*) FROM likes WHERE user_id = ?", ids[0])).isEqualTo(1);
    }
}
