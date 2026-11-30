package com.rizkysiregar.narrativ.social.internal;

import com.rizkysiregar.narrativ.support.RepositoryTestData;
import com.rizkysiregar.narrativ.support.PostgresRepositoryTest;
import com.rizkysiregar.narrativ.model.entity.UserEntity;
import com.rizkysiregar.narrativ.social.internal.FollowUserResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class UserBlockRepositoryTest extends PostgresRepositoryTest {

    @Autowired
    private UserBlockRepository blockRepository;
    @Autowired
    private TestEntityManager em;

    private RepositoryTestData data;
    private UserEntity alice;
    private UserEntity bob;

    @BeforeEach
    void setUp() {
        data = new RepositoryTestData(em);
        alice = data.user("alice");
        bob = data.user("bob_the");
    }

    @Test
    void blockingTwiceIsOneRowAndTheSecondInsertReportsNothingChanged() {
        assertEquals(1, blockRepository.insertIfAbsent(UUID.randomUUID(), alice.getId(), bob.getId()));
        assertEquals(0, blockRepository.insertIfAbsent(UUID.randomUUID(), alice.getId(), bob.getId()));
    }

    @Test
    void aBlockInEitherDirectionIsFoundBetweenTheTwo() {
        data.block(alice, bob);

        assertTrue(blockRepository.existsBetween(alice.getId(), bob.getId()));
        assertTrue(blockRepository.existsBetween(bob.getId(), alice.getId()));
        assertFalse(blockRepository.existsBetween(alice.getId(), data.user("carol").getId()));
    }

    @Test
    void unblockingRemovesOnlyTheBlockInThatDirection() {
        data.block(alice, bob);
        data.block(bob, alice);

        assertEquals(1, blockRepository.deleteByPair(alice.getId(), bob.getId()));
        assertEquals(0, blockRepository.deleteByPair(alice.getId(), bob.getId()));

        assertTrue(blockRepository.existsBetween(alice.getId(), bob.getId()), "bob's block of alice is still there");
    }

    @Test
    void deletingAnAccountRemovesTheBlocksItGaveAndReceived() {
        UserEntity carol = data.user("carol");
        data.block(alice, bob);
        data.block(carol, alice);
        data.block(bob, carol);

        assertEquals(2, blockRepository.deleteAllByUserId(alice.getId()));

        assertTrue(blockRepository.existsBetween(bob.getId(), carol.getId()));
        assertFalse(blockRepository.existsBetween(alice.getId(), bob.getId()));
        assertFalse(blockRepository.existsBetween(alice.getId(), carol.getId()));
    }

    @Test
    void everyoneRelatedByABlockIsListedWhicheverSideTheUserWasOn() {
        UserEntity carol = data.user("carol");
        UserEntity dave = data.user("dave1");
        data.block(alice, bob);          // alice blocked bob
        data.block(carol, alice);        // carol blocked alice
        data.block(bob, dave);           // nothing to do with alice

        List<UUID> related = blockRepository.findRelatedUserIds(alice.getId());

        assertEquals(2, related.size());
        assertTrue(related.containsAll(List.of(bob.getId(), carol.getId())));
    }

    @Test
    void theBlockedListShowsTheMostRecentFirstAndLeavesOutBannedAndDeletedAccounts() {
        UserEntity older = data.user("older");
        UserEntity newer = data.user("newer");
        UserEntity banned = data.bannedUser("banned");
        UserEntity deleted = data.deletedUser("gone");
        Instant now = Instant.now();
        data.block(alice, older, now.minusSeconds(300));
        data.block(alice, newer, now.minusSeconds(100));
        data.block(alice, banned, now.minusSeconds(50));
        data.block(alice, deleted, now.minusSeconds(10));
        data.block(bob, newer, now);   // somebody else's block never shows up in alice's list

        Page<FollowUserResponse> page = blockRepository.findBlockedUsers(alice.getId(), PageRequest.of(0, 10));

        assertEquals(List.of("newer", "older"), page.getContent().stream().map(FollowUserResponse::username).toList());
        assertEquals(2, page.getTotalElements());
    }

    @Test
    void theBlockedListIsPaged() {
        Instant now = Instant.now();
        for (int i = 0; i < 3; i++) {
            data.block(alice, data.user("target" + i), now.minusSeconds(100 - i));
        }

        Page<FollowUserResponse> first = blockRepository.findBlockedUsers(alice.getId(), PageRequest.of(0, 2));
        Page<FollowUserResponse> second = blockRepository.findBlockedUsers(alice.getId(), PageRequest.of(1, 2));

        assertEquals(List.of("target2", "target1"), first.getContent().stream().map(FollowUserResponse::username).toList());
        assertEquals(List.of("target0"), second.getContent().stream().map(FollowUserResponse::username).toList());
        assertEquals(3, first.getTotalElements());
    }
}
