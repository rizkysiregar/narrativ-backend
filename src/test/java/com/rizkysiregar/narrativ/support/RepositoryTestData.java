package com.rizkysiregar.narrativ.support;

import com.rizkysiregar.narrativ.engagement.entity.CommentEntity;
import com.rizkysiregar.narrativ.engagement.internal.LikeEntity;
import com.rizkysiregar.narrativ.post.entity.PostEntity;
import com.rizkysiregar.narrativ.post.entity.PostMediaEntity;
import com.rizkysiregar.narrativ.moderation.internal.ReportEntity;
import com.rizkysiregar.narrativ.social.internal.UserBlockEntity;
import com.rizkysiregar.narrativ.user.entity.UserEntity;
import com.rizkysiregar.narrativ.post.MediaType;
import com.rizkysiregar.narrativ.post.ModerationStatus;
import com.rizkysiregar.narrativ.moderation.internal.ReportReason;
import com.rizkysiregar.narrativ.moderation.ReportStatus;
import com.rizkysiregar.narrativ.moderation.internal.ReportTargetType;
import com.rizkysiregar.narrativ.user.UserStatus;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.UUID;

/** Rows for the repository tests, written straight through the entity manager so the tests do not need a service. */
public final class RepositoryTestData {

    private final TestEntityManager em;

    public RepositoryTestData(TestEntityManager em) {
        this.em = em;
    }

    public UserEntity user(String username) {
        UserEntity user = new UserEntity();
        user.setUsername(username);
        user.setEmail(username + "@mail.com");
        user.setPassword("hash-" + username);
        user.setFirstName("First");
        user.setLastName("Last");
        return em.persistAndFlush(user);
    }

    public UserEntity bannedUser(String username) {
        UserEntity user = user(username);
        user.setStatus(UserStatus.BANNED);
        return em.persistAndFlush(user);
    }

    public UserEntity deletedUser(String username) {
        UserEntity user = user(username);
        user.setDeleted(true);
        return em.persistAndFlush(user);
    }

    public PostEntity post(UserEntity author, String caption) {
        return post(author, caption, LocalDateTime.now());
    }

    public PostEntity post(UserEntity author, String caption, LocalDateTime createdAt) {
        return em.persistAndFlush(PostEntity.builder().user(author).caption(caption).createdAt(createdAt).build());
    }

    public PostEntity deletedPost(UserEntity author, String caption) {
        PostEntity post = post(author, caption);
        post.setDeleted(true);
        return em.persistAndFlush(post);
    }

    public PostEntity takenDownPost(UserEntity author, String caption) {
        PostEntity post = post(author, caption);
        post.setModerationStatus(ModerationStatus.TAKEN_DOWN);
        return em.persistAndFlush(post);
    }

    public void media(PostEntity post) {
        em.persistAndFlush(PostMediaEntity.builder().postId(post.getId()).position(0).mediaKey("k/" + UUID.randomUUID() + ".jpg")
                .mediaType(MediaType.IMAGE).createdAt(LocalDateTime.now()).build());
    }

    public void like(UserEntity user, PostEntity post) {
        em.persistAndFlush(LikeEntity.builder().user(user).post(post).createdAt(LocalDateTime.now()).build());
    }

    public void comment(UserEntity user, PostEntity post, String content) {
        em.persistAndFlush(CommentEntity.builder().user(user).post(post).content(content).build());
    }

    public void report(UserEntity reporter, PostEntity post, ReportStatus status) {
        em.persistAndFlush(ReportEntity.builder().reporterId(reporter.getId()).targetType(ReportTargetType.POST)
                .targetId(post.getId()).reason(ReportReason.SPAM).status(status).build());
    }

    /** {@code blocker} no longer wants to see {@code blocked}. */
    public void block(UserEntity blocker, UserEntity blocked) {
        block(blocker, blocked, Instant.now());
    }

    public void block(UserEntity blocker, UserEntity blocked, Instant createdAt) {
        em.persistAndFlush(UserBlockEntity.builder().id(UUID.randomUUID()).blockerId(blocker.getId())
                .blockedId(blocked.getId()).createdAt(createdAt).build());
    }

    public void clear() {
        em.flush();
        em.clear();
    }
}
