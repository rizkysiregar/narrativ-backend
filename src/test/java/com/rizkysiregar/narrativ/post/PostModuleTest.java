package com.rizkysiregar.narrativ.post;

import com.rizkysiregar.narrativ.audit.AuditLogService;
import com.rizkysiregar.narrativ.common.exception.BusinessException;
import com.rizkysiregar.narrativ.post.entity.PostEntity;
import com.rizkysiregar.narrativ.post.entity.PostMediaEntity;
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
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

/**
 * The post module on its own, through its published API, on a real PostgreSQL. What the unit tests of the module
 * cannot show: the persisted effect of a change, the admin query with its media sub-select, and the cleanup of the
 * files after the commit.
 */
@ModuleTest(extraIncludes = "user")
class PostModuleTest {

    // what the post module uses from other modules, and what the included user module needs in turn
    @MockitoBean
    FileStorageService fileStorageService;
    @MockitoBean
    AuditLogService auditLogService;
    @MockitoBean
    CredentialsPort credentialsPort;

    /** The clock bean belongs to the application's configuration, which a module test does not start. */
    @TestConfiguration
    static class Clocks {
        @Bean
        Clock clock() {
            return Clock.systemUTC();
        }
    }

    @Autowired
    PostCommands commands;
    @Autowired
    PostQueries queries;
    @Autowired
    EntityManager entityManager;
    @Autowired
    TransactionTemplate transactions;
    @Autowired
    JdbcTemplate jdbc;

    private final UUID admin = UUID.randomUUID();

    @AfterEach
    void clean() {
        jdbc.update("UPDATE posts SET pinned_comment_id = NULL");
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
        return user;
    }

    private PostEntity post(UserEntity author, String caption) {
        PostEntity post = PostEntity.builder().user(author).caption(caption).createdAt(LocalDateTime.now()).build();
        entityManager.persist(post);
        return post;
    }

    private void media(PostEntity post, int position, String key, MediaType type, String thumbnailKey) {
        entityManager.persist(PostMediaEntity.builder().postId(post.getId()).position(position).mediaKey(key)
                .mediaType(type).thumbnailKey(thumbnailKey).createdAt(LocalDateTime.now()).build());
    }

    /** A post of a new author, committed, so the module sees it as a request of its own would. */
    private UUID committedPost(String author, String caption) {
        return transactions.execute(status -> post(user(author), caption).getId());
    }

    @Test
    void aTakedownIsPersistedHidesThePostFromInteractionAndARestoreBringsItBack() {
        UUID id = committedPost("ani", "hello");
        assertThat(queries.findInteractableById(id)).isPresent();

        transactions.executeWithoutResult(status -> commands.takeDown(id, admin, "spam"));

        PostEntity taken = queries.findById(id).orElseThrow();
        assertThat(taken.getModerationStatus()).isEqualTo(ModerationStatus.TAKEN_DOWN);
        assertThat(taken.getModerationReason()).isEqualTo("spam");
        assertThat(taken.getModeratedBy()).isEqualTo(admin);
        assertThat(queries.findInteractableById(id)).isEmpty();
        assertThat(queries.existsInteractableById(id)).isFalse();

        transactions.executeWithoutResult(status -> commands.restore(id));

        assertThat(queries.findById(id).orElseThrow().getModerationStatus()).isEqualTo(ModerationStatus.ACTIVE);
        assertThat(queries.findInteractableById(id)).isPresent();
    }

    @Test
    void aTakedownOfAnAlreadyTakenDownPostIsRefusedAndChangesNothing() {
        UUID id = committedPost("budi", "hello");
        transactions.executeWithoutResult(status -> commands.takeDown(id, admin, "first"));

        assertThatThrownBy(() -> transactions.executeWithoutResult(status -> commands.takeDown(id, UUID.randomUUID(), "second")))
                .isInstanceOf(BusinessException.class);

        assertThat(queries.findById(id).orElseThrow().getModerationReason()).isEqualTo("first");
    }

    @Test
    void aCommentCanBePinnedAndUnpinned() {
        UUID id = committedPost("citra", "hello");
        // a pinned comment is a row of the engagement module's table: the foreign key needs it to exist
        UUID comment = UUID.randomUUID();
        jdbc.update("INSERT INTO comments (id, post_id, user_id, content, created_at) "
                + "SELECT ?, id, user_id, 'nice', now() FROM posts WHERE id = ?", comment, id);

        transactions.executeWithoutResult(status -> commands.setPinnedComment(id, comment));
        assertThat(queries.findById(id).orElseThrow().getPinnedCommentId()).isEqualTo(comment);

        transactions.executeWithoutResult(status -> commands.setPinnedComment(id, null));
        assertThat(queries.findById(id).orElseThrow().getPinnedCommentId()).isNull();
    }

    @Test
    void aHardDeleteRemovesThePostAndItsMediaRowsAndDeletesTheFilesOnlyAfterTheCommit() {
        UUID id = transactions.execute(status -> {
            PostEntity post = post(user("dewi"), "with media");
            media(post, 0, "dewi/POST_FEED/a.jpg", MediaType.IMAGE, null);
            media(post, 1, "dewi/POST_FEED/b.mp4", MediaType.VIDEO, "dewi/POST_FEED/b.jpg");
            return post.getId();
        });

        HardDeletedPost deleted = transactions.execute(status -> {
            HardDeletedPost result = commands.hardDelete(id);
            // inside the transaction nothing is deleted from storage yet
            verifyNoInteractions(fileStorageService);
            return result;
        });

        assertThat(deleted.media()).extracting(PostMediaEntity::getMediaKey)
                .containsExactly("dewi/POST_FEED/a.jpg", "dewi/POST_FEED/b.mp4");
        assertThat(queries.findById(id)).isEmpty();
        assertThat(queries.findMediaOfPost(id)).isEmpty();
        verify(fileStorageService).deleteObject("dewi/POST_FEED/a.jpg");
        verify(fileStorageService).deleteObject("dewi/POST_FEED/b.mp4");
        verify(fileStorageService).deleteObject("dewi/POST_FEED/b.jpg");
    }

    @Test
    void aRolledBackHardDeleteKeepsThePostAndNeverTouchesTheFiles() {
        UUID id = transactions.execute(status -> {
            PostEntity post = post(user("eko"), "keep me");
            media(post, 0, "eko/POST_FEED/a.jpg", MediaType.IMAGE, null);
            return post.getId();
        });

        transactions.executeWithoutResult(status -> {
            commands.hardDelete(id);
            status.setRollbackOnly();
        });

        assertThat(queries.findById(id)).isPresent();
        assertThat(queries.findMediaOfPost(id)).hasSize(1);
        verifyNoInteractions(fileStorageService);
    }

    @Test
    void theAdminListFiltersByMediaAuthorAndModerationOnTheRealDatabase() {
        UUID withVideo = transactions.execute(status -> {
            PostEntity post = post(user("fajar"), "has a video");
            media(post, 0, "fajar/POST_FEED/v.mp4", MediaType.VIDEO, null);
            return post.getId();
        });
        UUID captionOnly = committedPost("gita", "just words");
        transactions.executeWithoutResult(status -> commands.takeDown(captionOnly, admin, "rude"));

        List<UUID> videos = ids(new PostAdminCriteria(null, MediaType.VIDEO, null, null, null, null, null, null));
        List<UUID> noMedia = ids(new PostAdminCriteria(null, null, false, null, null, null, null, null));
        List<UUID> takenDown = ids(new PostAdminCriteria(null, null, null, ModerationStatus.TAKEN_DOWN, null, null, null, null));
        List<UUID> keyword = ids(new PostAdminCriteria(null, null, null, null, null, "WORDS", null, null));

        assertThat(videos).containsExactly(withVideo);
        assertThat(noMedia).containsExactly(captionOnly);
        assertThat(takenDown).containsExactly(captionOnly);
        assertThat(keyword).containsExactly(captionOnly);
        assertThat(ids(new PostAdminCriteria(null, null, null, null, null, null, null, null))).hasSize(2);
    }

    private List<UUID> ids(PostAdminCriteria criteria) {
        return queries.searchForAdmin(criteria, PageRequest.of(0, 10)).map(PostEntity::getId).getContent();
    }
}
