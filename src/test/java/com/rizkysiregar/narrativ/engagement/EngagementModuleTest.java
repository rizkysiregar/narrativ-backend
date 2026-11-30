package com.rizkysiregar.narrativ.engagement;

import com.rizkysiregar.narrativ.audit.AuditLogService;
import com.rizkysiregar.narrativ.common.exception.BusinessException;
import com.rizkysiregar.narrativ.engagement.entity.CommentEntity;
import com.rizkysiregar.narrativ.post.ModerationStatus;
import com.rizkysiregar.narrativ.post.entity.PostEntity;
import com.rizkysiregar.narrativ.support.ModuleTest;
import com.rizkysiregar.narrativ.user.CredentialsPort;
import com.rizkysiregar.narrativ.user.entity.UserEntity;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The engagement module on its own, through its published API, on a real PostgreSQL: the moderation of a comment, the
 * removal of everything of a post, the counts and the outbox row that is written in the caller's transaction.
 */
@ModuleTest(extraIncludes = {"post", "user", "social"})
class EngagementModuleTest {

    // what the engagement module uses from other modules, and what the included modules need in turn
    @MockitoBean
    AuditLogService auditLogService;
    @MockitoBean
    CredentialsPort credentialsPort;
    @MockitoBean
    com.rizkysiregar.narrativ.storage.FileStorageService fileStorageService;

    /** The clock bean belongs to the application's configuration, which a module test does not start. */
    @TestConfiguration
    static class Clocks {
        @Bean
        Clock clock() {
            return Clock.systemUTC();
        }
    }

    @Autowired
    CommentCommands commands;
    @Autowired
    EngagementQueries queries;
    @Autowired
    EngagementRecorder recorder;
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
        jdbc.update("DELETE FROM post_stats");
        jdbc.update("DELETE FROM likes");
        jdbc.update("DELETE FROM comments");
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
        entityManager.flush(); // the likes and comments are inserted with SQL, which must see the row
        return user;
    }

    private PostEntity post(UserEntity author) {
        PostEntity post = PostEntity.builder().user(author).caption("a post").createdAt(LocalDateTime.now()).build();
        entityManager.persist(post);
        entityManager.flush();
        return post;
    }

    private UUID comment(PostEntity post, UserEntity author, String content) {
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO comments (id, post_id, user_id, content, created_at, moderation_status) "
                + "VALUES (?, ?, ?, ?, now(), 'ACTIVE')", id, post.getId(), author.getId(), content);
        return id;
    }

    private void like(PostEntity post, UserEntity who) {
        jdbc.update("INSERT INTO likes (id, user_id, post_id, created_at) VALUES (?, ?, ?, now())",
                UUID.randomUUID(), who.getId(), post.getId());
    }

    /** A post of one author with a comment of another: [postId, authorId, commenterId, commentId]. */
    private UUID[] postWithComment() {
        return transactions.execute(status -> {
            UserEntity author = user("ani");
            UserEntity commenter = user("budi");
            PostEntity post = post(author);
            return new UUID[]{post.getId(), author.getId(), commenter.getId(), comment(post, commenter, "nice")};
        });
    }

    @Test
    void aCommentTakedownIsPersistedAndARestoreClearsIt() {
        UUID commentId = postWithComment()[3];

        CommentEntity taken = commands.takeDown(commentId, admin, "abuse");

        assertThat(taken.getModerationStatus()).isEqualTo(ModerationStatus.TAKEN_DOWN);
        CommentEntity stored = queries.findCommentById(commentId).orElseThrow();
        assertThat(stored.getModerationStatus()).isEqualTo(ModerationStatus.TAKEN_DOWN);
        assertThat(stored.getModeratedBy()).isEqualTo(admin);
        assertThat(stored.getModerationReason()).isEqualTo("abuse");
        assertThat(stored.getModeratedAt()).isNotNull();

        commands.restore(commentId);

        CommentEntity restored = queries.findCommentById(commentId).orElseThrow();
        assertThat(restored.getModerationStatus()).isEqualTo(ModerationStatus.ACTIVE);
        assertThat(restored.getModeratedBy()).isNull();
        assertThat(restored.getModerationReason()).isNull();
        assertThat(restored.getModeratedAt()).isNull();
    }

    @Test
    void takingDownTwiceOrRestoringAnActiveCommentIsRefused() {
        UUID commentId = postWithComment()[3];

        assertThatThrownBy(() -> commands.restore(commentId)).isInstanceOf(BusinessException.class);
        commands.takeDown(commentId, admin, "first");
        assertThatThrownBy(() -> commands.takeDown(commentId, admin, "second")).isInstanceOf(BusinessException.class);

        assertThat(queries.findCommentById(commentId).orElseThrow().getModerationReason()).isEqualTo("first");
    }

    @Test
    void deletingAllOfAPostRemovesItsLikesAndCommentsAndReportsHowMany() {
        UUID[] ids = transactions.execute(status -> {
            UserEntity author = user("citra");
            UserEntity fan1 = user("dewi");
            UserEntity fan2 = user("eko");
            PostEntity post = post(author);
            PostEntity other = post(author);
            like(post, fan1);
            like(post, fan2);
            like(other, fan1);
            comment(post, fan1, "one");
            comment(post, fan2, "two");
            comment(other, fan2, "elsewhere");
            return new UUID[]{post.getId(), other.getId()};
        });

        RemovedEngagement removed = commands.deleteAllOfPost(ids[0]);

        assertThat(removed).isEqualTo(new RemovedEngagement(2, 2));
        assertThat(queries.countLikesOfPost(ids[0])).isZero();
        assertThat(queries.countCommentsOfPost(ids[0])).isZero();
        // the other post of the same people is untouched
        assertThat(queries.countLikesOfPost(ids[1])).isEqualTo(1);
        assertThat(queries.countCommentsOfPost(ids[1])).isEqualTo(1);
    }

    @Test
    void theCountsAndTheLikedSetAreReadPerPostAndPerUser() {
        UUID[] ids = transactions.execute(status -> {
            UserEntity author = user("fajar");
            UserEntity fan = user("gita");
            PostEntity liked = post(author);
            PostEntity plain = post(author);
            like(liked, fan);
            like(liked, author);
            comment(liked, fan, "c");
            return new UUID[]{liked.getId(), plain.getId(), fan.getId()};
        });

        Map<UUID, Long> likes = queries.likeCountsByPost(List.of(ids[0], ids[1]));

        assertThat(likes.get(ids[0])).isEqualTo(2);
        assertThat(likes.getOrDefault(ids[1], 0L)).isZero();
        assertThat(queries.commentCountsByPost(List.of(ids[0], ids[1]), ids[2]).get(ids[0])).isEqualTo(1);
        assertThat(queries.likedPostIds(ids[2], List.of(ids[0], ids[1]))).isEqualTo(Set.of(ids[0]));
        assertThat(queries.hasLiked(ids[2], ids[0])).isTrue();
        assertThat(queries.hasLiked(ids[2], ids[1])).isFalse();
    }

    @Test
    void theAdminCommentSearchFiltersOnModerationAuthorAndKeyword() {
        UUID[] ids = postWithComment();
        UUID second = transactions.execute(status -> {
            PostEntity post = entityManager.find(PostEntity.class, ids[0]);
            return comment(post, entityManager.find(UserEntity.class, ids[1]), "Something RUDE");
        });
        commands.takeDown(second, admin, "rude");

        List<UUID> taken = found(new CommentAdminCriteria(null, null, ModerationStatus.TAKEN_DOWN, null));
        List<UUID> byCommenter = found(new CommentAdminCriteria(null, ids[2], null, null));
        List<UUID> byKeyword = found(new CommentAdminCriteria(ids[0], null, null, "rude"));

        assertThat(taken).containsExactly(second);
        assertThat(byCommenter).containsExactly(ids[3]);
        assertThat(byKeyword).containsExactly(second);
        assertThat(found(new CommentAdminCriteria(ids[0], null, null, null))).hasSize(2);
    }

    private List<UUID> found(CommentAdminCriteria criteria) {
        return queries.searchCommentsForAdmin(criteria, PageRequest.of(0, 10)).map(CommentEntity::getId).getContent();
    }

    @Test
    void recordingAnEngagementNeedsTheCallersTransactionAndWritesOneOutboxRowInIt() {
        UUID[] ids = postWithComment();

        assertThatThrownBy(() -> recorder.record(EngagementType.LIKED, ids[0], ids[1], ids[2]))
                .isInstanceOf(IllegalTransactionStateException.class);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM engagement_outbox", Integer.class)).isZero();

        transactions.executeWithoutResult(status -> recorder.record(EngagementType.LIKED, ids[0], ids[1], ids[2]));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM engagement_outbox WHERE type = 'LIKED' AND post_id = ?",
                Integer.class, ids[0])).isEqualTo(1);

        transactions.executeWithoutResult(status -> {
            recorder.record(EngagementType.UNLIKED, ids[0], ids[1], ids[2]);
            status.setRollbackOnly();
        });
        assertThat(jdbc.queryForObject("SELECT count(*) FROM engagement_outbox", Integer.class)).isEqualTo(1);
    }
}
