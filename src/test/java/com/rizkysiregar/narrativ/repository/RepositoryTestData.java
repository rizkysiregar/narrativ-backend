package com.rizkysiregar.narrativ.repository;

import com.rizkysiregar.narrativ.model.entity.PostEntity;
import com.rizkysiregar.narrativ.model.entity.UserBlockEntity;
import com.rizkysiregar.narrativ.model.entity.UserEntity;
import com.rizkysiregar.narrativ.model.enums.UserStatus;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.UUID;

/** Rows for the repository tests, written straight through the entity manager so the tests do not need a service. */
final class RepositoryTestData {

    private final TestEntityManager em;

    RepositoryTestData(TestEntityManager em) {
        this.em = em;
    }

    UserEntity user(String username) {
        UserEntity user = new UserEntity();
        user.setUsername(username);
        user.setEmail(username + "@mail.com");
        user.setPassword("hash-" + username);
        user.setFirstName("First");
        user.setLastName("Last");
        return em.persistAndFlush(user);
    }

    UserEntity bannedUser(String username) {
        UserEntity user = user(username);
        user.setStatus(UserStatus.BANNED);
        return em.persistAndFlush(user);
    }

    UserEntity deletedUser(String username) {
        UserEntity user = user(username);
        user.setDeleted(true);
        return em.persistAndFlush(user);
    }

    PostEntity post(UserEntity author, String caption) {
        return em.persistAndFlush(PostEntity.builder().user(author).caption(caption).createdAt(LocalDateTime.now()).build());
    }

    /** {@code blocker} no longer wants to see {@code blocked}. */
    void block(UserEntity blocker, UserEntity blocked) {
        em.persistAndFlush(UserBlockEntity.builder().id(UUID.randomUUID()).blockerId(blocker.getId())
                .blockedId(blocked.getId()).createdAt(Instant.now()).build());
    }

    void clear() {
        em.flush();
        em.clear();
    }
}
